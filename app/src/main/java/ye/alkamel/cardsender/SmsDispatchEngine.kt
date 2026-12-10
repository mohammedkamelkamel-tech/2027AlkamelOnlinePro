package ye.alkamel.cardsender

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.telephony.SmsManager
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Isolated per-SIM SMS dispatch engine.
 *
 * Completely decouples Telephony/SmsManager IPC from message parsing, database transactions,
 * and card inventory dispensing:
 * 1. Serializes outgoing SmsManager calls per physical SIM (SIM 1 and SIM 2 have independent locks)
 *    so rapid consecutive Jaib/Wallet/Loan/Reward SMS never collide on SIM 1's modem.
 * 2. Enforces safe inter-SMS pacing on real devices between consecutive sends on the same SIM.
 * 3. Re-validates the live subscriptionId via [SimRouting.resolveForSending] before every attempt.
 * 4. Automatically retries transient SmsManager submission exceptions with backoff.
 * 5. Provides a daemon scheduler for automatic delayed retries after transient carrier callbacks
 *    (e.g., RESULT_ERROR_GENERIC_FAILURE, RESULT_ERROR_NO_SERVICE, RESULT_ERROR_LIMIT_EXCEEDED).
 */
object SmsDispatchEngine {

    private const val TAG = "AlKamelSmsDispatch"
    const val MAX_AUTO_RETRIES = 2

    private val isRobolectric: Boolean
        get() = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private val sim1Lock = ReentrantLock(true)
    private val sim2Lock = ReentrantLock(true)
    private val lastDispatchElapsedMs = LongArray(3) // indexed by SIM1 (1) / SIM2 (2)

    private val retryScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "alkamel-sms-retry-scheduler").apply { isDaemon = true }
    }

    /** Dedicated daemon executor for asynchronous manual/background SMS dispatch off the UI thread. */
    private val asyncDispatchExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "alkamel-sms-async-dispatch").apply { isDaemon = true }
    }

    /** Minimum spacing between consecutive SMS submissions on the same SIM (real devices only by default). */
    @Volatile
    internal var interSmsSpacingMsOverride: Long? = null

    /** Base backoff for immediate retry when SmsManager IPC throws transiently. */
    @Volatile
    internal var immediateRetryBackoffMsOverride: Long? = null

    /** Maximum immediate retries on transient SmsManager IPC exceptions (2 retries = 3 attempts). */
    @Volatile
    internal var maxImmediateSubmitRetries: Int = 2

    /** Delayed retry intervals after transient Android Telephony sent-callback errors. */
    @Volatile
    internal var callbackRetryDelaysMs: List<Long> = listOf(4_000L, 10_000L)

    /** Allows tests to pause/resume automatic retry scheduling deterministically. */
    @Volatile
    internal var autoRetryEnabled: Boolean = true

    internal fun effectiveSpacingMs(): Long =
        interSmsSpacingMsOverride ?: if (isRobolectric) 0L else 1_200L

    internal fun effectiveImmediateBackoffMs(): Long =
        immediateRetryBackoffMsOverride ?: if (isRobolectric) 0L else 1_500L

    internal fun resetTestOverrides() {
        interSmsSpacingMsOverride = null
        immediateRetryBackoffMsOverride = null
        maxImmediateSubmitRetries = 2
        callbackRetryDelaysMs = listOf(4_000L, 10_000L)
        autoRetryEnabled = true
        lastDispatchElapsedMs[SimRouting.SIM1] = 0L
        lastDispatchElapsedMs[SimRouting.SIM2] = 0L
    }

    private fun simLock(sim: Int): ReentrantLock =
        if (SimRouting.normalizeSim(sim) == SimRouting.SIM2) sim2Lock else sim1Lock

    /**
     * Executes an outgoing SMS operation strictly serialized on the target physical SIM,
     * re-validating the SIM subscription route right before IPC, spacing back-to-back sends
     * on the same SIM, and automatically retrying transient SmsManager exceptions.
     */
    fun dispatchSerialized(
        context: Context,
        requestedSim: Int,
        providedSubscriptionId: Int,
        block: (route: SimResolutionResult, smsManager: SmsManager) -> Unit
    ): CardSendResult {
        val app = context.applicationContext
        val normalizedSim = SimRouting.normalizeSim(requestedSim)
        val lock = simLock(normalizedSim)

        return lock.withLock {
            val totalAttempts = 1 + maxImmediateSubmitRetries.coerceAtLeast(0)
            var lastError = "تعذر إرسال رسالة SMS عبر ${SimRouting.label(normalizedSim)}"

            for (attemptIndex in 0 until totalAttempts) {
                val route = SimRouting.resolveForSending(app, normalizedSim, providedSubscriptionId)
                if (!route.isValid) {
                    return@withLock CardSendResult(
                        success = false,
                        error = route.errorMessage ?: "تعذر تحديد ${SimRouting.label(normalizedSim)} بدقة للإرسال"
                    )
                }

                awaitSimPacingLocked(route.sim)

                try {
                    val smsManager = SimRouting.smsManagerForSubscription(app, route.subscriptionId)
                    block(route, smsManager)
                    lastDispatchElapsedMs[SimRouting.normalizeSim(route.sim)] = SystemClock.elapsedRealtime()
                    if (attemptIndex > 0) {
                        Log.i(TAG, "SMS submit succeeded on retry #${attemptIndex + 1} via ${SimRouting.label(route.sim)} (subId=${route.subscriptionId})")
                    }
                    return@withLock CardSendResult(true)
                } catch (sec: SecurityException) {
                    Log.e(TAG, "SMS permission denied during send on ${SimRouting.label(route.sim)}", sec)
                    return@withLock CardSendResult(
                        success = false,
                        error = "صلاحية إرسال الرسائل SMS غير ممنوحة أو محجوبة من النظام"
                    )
                } catch (e: Exception) {
                    lastError = describeException(e, route.sim)
                    Log.w(
                        TAG,
                        "SMS submit attempt ${attemptIndex + 1}/$totalAttempts failed on ${SimRouting.label(route.sim)} (subId=${route.subscriptionId}): $lastError",
                        e
                    )
                    if (attemptIndex + 1 < totalAttempts) {
                        val backoff = effectiveImmediateBackoffMs() * (attemptIndex + 1)
                        sleepQuietly(backoff)
                    }
                }
            }

            CardSendResult(false, lastError)
        }
    }

    /**
     * Submits a tracked SMS (single or multipart) through the isolated per-SIM channel
     * with attempt-scoped PendingIntent callbacks so retries never collide in Android.
     */
    fun submitTrackedSms(
        context: Context,
        phone: String,
        message: String,
        requestedSim: Int,
        providedSubscriptionId: Int,
        trackingId: String,
        attempt: Int = 0,
        buildCallbackIntent: (partIndex: Int, partCount: Int, attempt: Int) -> Intent
    ): CardSendResult {
        val cleanPhone = phone.trim()
        if (cleanPhone.isBlank()) {
            return CardSendResult(false, "رقم هاتف المشترك فارغ أو غير صالح")
        }
        if (message.isBlank()) {
            return CardSendResult(false, "نص رسالة SMS فارغ")
        }
        val app = context.applicationContext
        return dispatchSerialized(app, requestedSim, providedSubscriptionId) { _, smsManager ->
            val parts = smsManager.divideMessage(message)
            require(!parts.isNullOrEmpty()) { "تعذر تقسيم رسالة SMS قبل الإرسال" }
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            parts.indices.forEach { partIndex ->
                val callback = buildCallbackIntent(partIndex, parts.size, attempt)
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        app,
                        ("$trackingId:a$attempt:p$partIndex").hashCode(),
                        callback,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
            if (parts.size == 1) {
                smsManager.sendTextMessage(cleanPhone, null, message, sentIntents[0], null)
            } else {
                smsManager.sendMultipartTextMessage(cleanPhone, null, ArrayList(parts), sentIntents, null)
            }
        }
    }

    /** Submits an untracked plain SMS reply through the same per-SIM serialized channel. */
    fun submitPlainSms(
        context: Context,
        phone: String,
        message: String,
        requestedSim: Int,
        providedSubscriptionId: Int
    ): CardSendResult {
        val cleanPhone = phone.trim()
        if (cleanPhone.isBlank() || message.isBlank()) {
            return CardSendResult(false, "بيانات الرسالة غير مكتملة")
        }
        return dispatchSerialized(context, requestedSim, providedSubscriptionId) { _, smsManager ->
            val parts = smsManager.divideMessage(message)
            if (parts.size <= 1) {
                smsManager.sendTextMessage(cleanPhone, null, message, null, null)
            } else {
                smsManager.sendMultipartTextMessage(cleanPhone, null, ArrayList(parts), null, null)
            }
        }
    }

    /** Executes an isolated dispatch action on the dedicated background dispatcher thread. */
    fun executeAsync(context: Context, wakeTag: String, block: () -> Unit) {
        val app = context.applicationContext
        asyncDispatchExecutor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, wakeTag, 25_000L)
            try {
                CardStore.initializeFiles(app)
                block()
            } catch (e: Exception) {
                Log.e(TAG, "Async SMS dispatch failed ($wakeTag)", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
            }
        }
    }

    /** Schedules a delayed automatic retry with WakeLock protection on a daemon thread. */
    fun scheduleRetry(
        context: Context,
        wakeTag: String,
        nextAttempt: Int,
        block: () -> Unit
    ): ScheduledFuture<*>? {
        if (!autoRetryEnabled) return null
        val app = context.applicationContext
        val delayMs = retryDelayForAttempt(nextAttempt)
        return retryScheduler.schedule({
            val wakeLock = BackgroundWakeLock.acquire(app, wakeTag, 25_000L)
            try {
                CardStore.initializeFiles(app)
                block()
            } catch (e: Exception) {
                Log.e(TAG, "Scheduled SMS retry failed ($wakeTag)", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
            }
        }, delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
    }

    /** Schedules a one-shot delayed background watchdog task on real devices (no-op under Robolectric). */
    fun scheduleWatchdog(
        context: Context,
        wakeTag: String,
        delayMs: Long,
        block: () -> Unit
    ): ScheduledFuture<*>? {
        if (isRobolectric) return null
        val app = context.applicationContext
        return retryScheduler.schedule({
            val wakeLock = BackgroundWakeLock.acquire(app, wakeTag, 25_000L)
            try {
                CardStore.initializeFiles(app)
                block()
            } catch (e: Exception) {
                Log.e(TAG, "Scheduled watchdog failed ($wakeTag)", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
            }
        }, delayMs.coerceAtLeast(500L), TimeUnit.MILLISECONDS)
    }

    fun retryDelayForAttempt(nextAttempt: Int): Long {
        if (callbackRetryDelaysMs.isEmpty()) return 0L
        val idx = (nextAttempt - 1).coerceIn(0, callbackRetryDelaysMs.lastIndex)
        return callbackRetryDelaysMs[idx].coerceAtLeast(0L)
    }

    /**
     * Classifies whether an Android SmsManager sent-callback error code is transient/retryable
     * (e.g., SIM 1 modem busy, brief signal loss, rate limit, RIL retry request).
     */
    fun isRetryableCallbackError(resultCode: Int): Boolean = when (resultCode) {
        SmsManager.RESULT_ERROR_GENERIC_FAILURE,
        SmsManager.RESULT_ERROR_NO_SERVICE,
        SmsManager.RESULT_ERROR_RADIO_OFF,
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED,
        100, // RESULT_RIL_RADIO_NOT_AVAILABLE
        101, // RESULT_RIL_SMS_SEND_FAIL_RETRY
        102, // RESULT_RIL_NETWORK_REJECT
        105, // RESULT_NO_RESOURCES / RESULT_RIL_NO_MEMORY
        108, // RESULT_NETWORK_ERROR / RESULT_RIL_NETWORK_ERR
        111, // RESULT_MODEM_ERROR / RESULT_RIL_MODEM_ERR
        112, // RESULT_RIL_NETWORK_NOT_READY
        113, // RESULT_RIL_OPERATION_NOT_ALLOWED
        114, // RESULT_RIL_NO_RESOURCES
        122, // RESULT_SYSTEM_ERROR
        123  // RESULT_INTERNAL_ERROR
        -> true
        else -> false
    }

    /**
     * Returns a clear, human-readable Arabic diagnosis for any Android SmsManager result code.
     */
    fun describeSendError(resultCode: Int, sim: Int = SimRouting.SIM1): String {
        val simLabel = SimRouting.label(sim)
        return when (resultCode) {
            SmsManager.RESULT_ERROR_GENERIC_FAILURE ->
                "فشل إرسال SMS عبر $simLabel (خطأ عام في الشبكة أو انشغال الشريحة/نفاد الرصيد)"
            SmsManager.RESULT_ERROR_NO_SERVICE ->
                "فشل إرسال SMS عبر $simLabel: لا توجد خدمة شبكة حالياً"
            SmsManager.RESULT_ERROR_NULL_PDU ->
                "فشل إرسال SMS عبر $simLabel: بيانات الرسالة غير صالحة"
            SmsManager.RESULT_ERROR_RADIO_OFF ->
                "فشل إرسال SMS عبر $simLabel: الراديو/الشبكة متوقف أو وضع الطيران مفعّل"
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED ->
                "فشل إرسال SMS عبر $simLabel: تجاوز حد الإرسال السريع للنظام"
            SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED ->
                "فشل إرسال SMS عبر $simLabel: غير مسموح بالإرسال إلى هذا الرقم"
            SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED ->
                "فشل إرسال SMS عبر $simLabel: تم حظر الإرسال إلى هذا الرقم من النظام"
            100 -> "فشل إرسال SMS عبر $simLabel: شريحة الاتصال غير جاهزة مؤقتاً"
            101 -> "فشل إرسال SMS عبر $simLabel: الشبكة طلبت إعادة المحاولة"
            102 -> "فشل إرسال SMS عبر $simLabel: رفض مؤقت من الشبكة"
            105, 114 -> "فشل إرسال SMS عبر $simLabel: موارد المودم مشغولة حالياً"
            108 -> "فشل إرسال SMS عبر $simLabel: خطأ مؤقت في شبكة الاتصالات"
            111 -> "فشل إرسال SMS عبر $simLabel: خطأ مؤقت في مودم الشريحة"
            112 -> "فشل إرسال SMS عبر $simLabel: الشبكة غير جاهزة بعد"
            else -> "فشل إرسال SMS عبر $simLabel (رمز الخطأ $resultCode)"
        }
    }

    private fun describeException(e: Exception, sim: Int): String {
        val detail = e.localizedMessage?.trim().orEmpty()
        val simLabel = SimRouting.label(sim)
        return if (detail.isNotBlank()) {
            "تعذر إرسال SMS عبر $simLabel: $detail"
        } else {
            "تعذر إرسال SMS عبر $simLabel (${e.javaClass.simpleName})"
        }
    }

    private fun awaitSimPacingLocked(sim: Int) {
        val spacingMs = effectiveSpacingMs()
        if (spacingMs <= 0L) return
        val idx = SimRouting.normalizeSim(sim)
        val last = lastDispatchElapsedMs[idx]
        if (last <= 0L) return
        val elapsed = SystemClock.elapsedRealtime() - last
        val waitMs = spacingMs - elapsed
        if (waitMs > 0L) {
            sleepQuietly(waitMs)
        }
    }

    private fun sleepQuietly(ms: Long) {
        if (ms <= 0L) return
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
