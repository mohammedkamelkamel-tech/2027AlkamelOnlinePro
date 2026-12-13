package ye.alkamel.cardsender

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Result of resolving the outgoing SIM 1 (slot 0) SMS route.
 * When SIM 1 is unavailable on a dual-SIM device, [isValid] is false and [errorMessage]
 * explains the reason clearly without ever falling back silently to SIM 2.
 */
data class SimResolutionResult(
    val sim: Int = SimRouting.SIM1,
    val subscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
    val matchedActiveSim: Boolean = true,
    val errorMessage: String? = null
) {
    val isValid: Boolean get() = errorMessage == null
}

/**
 * Strict SIM 1 (slot index 0) SMS routing engine for «الكامل اونلاين برو».
 *
 * Guarantees across Android API 24–35:
 * 1. Every automatic & manual outgoing SMS (cards, wallet transfers, contest prizes, loans,
 *    rewards, delayed transfers, notices, and resends) is bound STRICTLY to SIM 1 (slot 0).
 * 2. Ignores the system default SMS SIM if it points to SIM 2, and ignores incoming SMS
 *    subscriptionIds from SIM 2.
 * 3. If SIM 1 is absent, disabled, or unverifiable on a multi-SIM device, returns an explicit
 *    error result and NEVER falls back silently to SIM 2.
 */
object SimRouting {
    private const val TAG = "AlKamelSimRouting"
    const val DEFAULT_SIM = 1
    const val SIM1 = DEFAULT_SIM
    const val SIM1_SLOT_INDEX = 0

    private val SUBSCRIPTION_ID_EXTRAS = listOf(
        SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
        "subscription",
        "subId",
        "sub_id",
        "android.telephony.extra.SUBSCRIPTION_ID"
    )

    fun normalizeSim(sim: Int = DEFAULT_SIM): Int = SIM1

    /** Returns the system's active default SMS subscriptionId, or INVALID_SUBSCRIPTION_ID if unavailable. */
    fun defaultSmsSubscriptionId(): Int {
        val subId = runCatching { SubscriptionManager.getDefaultSmsSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        return if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0) {
            subId
        } else {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
    }

    /** Extracts a valid subscriptionId from an incoming SMS intent if present, otherwise null. */
    fun subscriptionIdFromIntent(intent: Intent?): Int? {
        val extras = intent?.extras ?: return null
        for (key in SUBSCRIPTION_ID_EXTRAS) {
            if (!extras.containsKey(key)) continue
            @Suppress("DEPRECATION")
            val value = readIntExtraCompat(extras.get(key)) ?: continue
            if (value != SubscriptionManager.INVALID_SUBSCRIPTION_ID && value >= 0) {
                return value
            }
        }
        return null
    }

    /** Incoming SMS is always normalized to SIM 1 logical channel for processing/inventory. */
    fun simFromIntent(context: Context, intent: Intent?): Int = SIM1

    fun simFromIntent(intent: Intent?): Int = SIM1

    fun simFromSubscriptionId(context: Context, subscriptionId: Int): Int = SIM1

    /**
     * Returns true if the device reports more than 1 SIM slot/modem or has any active SIM
     * in a non-SIM-1 slot (slot index > 0).
     */
    @Suppress("DEPRECATION")
    fun isMultiSimDevice(context: Context, activeSubs: List<SubscriptionInfo>? = null): Boolean {
        val app = context.applicationContext
        val subs = activeSubs ?: readActiveSubscriptionsOrNull(app)
        if (subs != null && (subs.size > 1 || subs.any { it.simSlotIndex > SIM1_SLOT_INDEX })) {
            return true
        }
        val tm = runCatching { app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager }.getOrNull()
        val modemCount = if (tm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { tm.activeModemCount }.getOrDefault(1)
            } else {
                runCatching { tm.phoneCount }.getOrDefault(1)
            }
        } else {
            1
        }
        return modemCount > 1
    }

    /**
     * Resolves SIM 1 (slot index 0) strictly for outgoing SMS.
     * Never falls back to SIM 2 when SIM 1 is unavailable or unverifiable on a multi-SIM device.
     */
    fun resolveSubscriptionForSim(context: Context, requestedSim: Int = SIM1): SimResolutionResult {
        val app = context.applicationContext
        val hasPhoneState = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

        if (hasPhoneState) {
            val subMgr = runCatching {
                app.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            }.getOrNull()
            val activeSubs = readActiveSubscriptionsOrNull(app, subMgr)

            val sim1Info = activeSubs?.firstOrNull {
                it.simSlotIndex == SIM1_SLOT_INDEX && it.subscriptionId >= 0
            } ?: runCatching {
                subMgr?.getActiveSubscriptionInfoForSimSlotIndex(SIM1_SLOT_INDEX)
            }.getOrNull()?.takeIf { it.subscriptionId >= 0 }

            if (sim1Info != null) {
                val slotError = checkSim1HardwareState(app)
                if (slotError != null) {
                    Log.w(TAG, "SIM 1 slot 0 hardware state blocked send: $slotError")
                    return SimResolutionResult(
                        sim = SIM1,
                        subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                        matchedActiveSim = false,
                        errorMessage = slotError
                    )
                }
                return SimResolutionResult(
                    sim = SIM1,
                    subscriptionId = sim1Info.subscriptionId,
                    matchedActiveSim = true,
                    errorMessage = null
                )
            }

            // SIM 1 (slot 0) was NOT found in active subscriptions.
            val hasOtherActiveSim = activeSubs?.any { it.simSlotIndex > SIM1_SLOT_INDEX } == true
            if (hasOtherActiveSim) {
                val reason = "الشريحة 1 (SIM 1) غير متاحة أو غير مفعّلة حالياً؛ تم إيقاف الإرسال ومنع التحويل التلقائي إلى الشريحة 2"
                Log.e(TAG, "Blocked SMS send: SIM 1 absent/disabled while another slot is active")
                return SimResolutionResult(
                    sim = SIM1,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = reason
                )
            }

            if (isMultiSimDevice(app, activeSubs)) {
                val reason = "تعذر العثور على الشريحة 1 (SIM 1) نشطة على الجهاز؛ تم إيقاف الإرسال ومنع التحويل إلى الشريحة 2"
                Log.e(TAG, "Blocked SMS send on multi-SIM device: no active SIM 1 subscription")
                return SimResolutionResult(
                    sim = SIM1,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = reason
                )
            }

            // Single-SIM device (no SIM 2 slot exists on hardware)
            val singleSimError = checkSingleSimHardwareState(app)
            if (singleSimError != null) {
                Log.e(TAG, "Blocked SMS send on single-SIM device: $singleSimError")
                return SimResolutionResult(
                    sim = SIM1,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = singleSimError
                )
            }

            val defaultSubId = defaultSmsSubscriptionId()
            return SimResolutionResult(
                sim = SIM1,
                subscriptionId = defaultSubId,
                matchedActiveSim = defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                errorMessage = null
            )
        }

        // READ_PHONE_STATE is NOT granted:
        // On a multi-SIM device we cannot distinguish SIM 1 from SIM 2, so refuse rather than risk SIM 2!
        if (isMultiSimDevice(app, activeSubs = null)) {
            val reason = "يلزم منح صلاحية «الهاتف / حالة الشريحة» (READ_PHONE_STATE) للتحقق من الشريحة 1 (SIM 1) ومنع الإرسال عبر الشريحة 2"
            Log.e(TAG, "Blocked SMS send on multi-SIM device without READ_PHONE_STATE")
            return SimResolutionResult(
                sim = SIM1,
                subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                matchedActiveSim = false,
                errorMessage = reason
            )
        }

        // Single-SIM device without READ_PHONE_STATE: only one SIM exists, safe to use default SMS subId.
        val defaultSubId = defaultSmsSubscriptionId()
        return SimResolutionResult(
            sim = SIM1,
            subscriptionId = defaultSubId,
            matchedActiveSim = defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID,
            errorMessage = null
        )
    }

    /**
     * Resolves the outgoing SMS route strictly to SIM 1 (slot 0).
     * Intentionally ignores [providedSubscriptionId] (which may originate from an incoming SIM 2 SMS)
     * and ignores the system default SMS SIM if it points to SIM 2.
     */
    fun resolveForSending(
        context: Context,
        requestedSim: Int = SIM1,
        providedSubscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): SimResolutionResult = resolveSubscriptionForSim(context, SIM1)

    /**
     * Returns an [SmsManager] strictly bound to the resolved SIM 1 route.
     * On multi-SIM devices, NEVER falls back silently to [defaultSmsManager] (which may point to SIM 2).
     */
    fun smsManagerForSim1(context: Context, route: SimResolutionResult): SmsManager {
        val app = context.applicationContext
        if (!route.isValid) {
            throw IllegalStateException(route.errorMessage ?: "تعذر إرسال SMS عبر الشريحة 1 (SIM 1)")
        }
        val multiSim = isMultiSimDevice(app)
        val targetSubId = route.subscriptionId

        if (targetSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && targetSubId >= 0) {
            val bound = createBoundSmsManager(app, targetSubId)
            if (bound != null) {
                if (multiSim) {
                    val actualSubId = runCatching { bound.subscriptionId }
                        .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                    if (actualSubId >= 0 && actualSubId != targetSubId) {
                        val err = "رفض النظام ربط الإرسال بالشريحة 1 (المطلوب=$targetSubId، الفعلي=$actualSubId)؛ تم إلغاء الإرسال لمنع التحويل إلى الشريحة 2"
                        Log.e(TAG, err)
                        throw IllegalStateException(err)
                    }
                }
                return bound
            }
            if (multiSim) {
                val err = "تعذر إنشاء مرسل SMS للشريحة 1 (SIM 1)؛ تم إلغاء الإرسال لمنع التحويل التلقائي إلى الشريحة 2"
                Log.e(TAG, err)
                throw IllegalStateException(err)
            }
        } else if (multiSim) {
            val err = "معرف الشريحة 1 (SIM 1) غير متاح على الجهاز؛ تم إلغاء الإرسال لمنع التحويل التلقائي إلى الشريحة 2"
            Log.e(TAG, err)
            throw IllegalStateException(err)
        }

        val fallback = defaultSmsManager(app)
        logRoute("defaultSmsManager(singleSim)", targetSubId, fallback)
        return fallback
    }

    /**
     * Returns an [SmsManager] bound to SIM 1 (slot 0) or the specified valid subscriptionId.
     * On multi-SIM devices, resolves SIM 1 strictly so SIM 2 is never used.
     */
    @Suppress("DEPRECATION")
    fun smsManagerForSubscription(
        context: Context,
        subscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): SmsManager {
        val app = context.applicationContext
        val resolved = resolveSubscriptionForSim(app, SIM1)
        if (resolved.isValid && resolved.subscriptionId >= 0) {
            return smsManagerForSim1(app, resolved)
        }
        if (isMultiSimDevice(app)) {
            throw IllegalStateException(
                resolved.errorMessage ?: "الشريحة 1 (SIM 1) غير متاحة؛ تم إلغاء الإرسال لمنع التحويل إلى الشريحة 2"
            )
        }
        val targetSubId = if (subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subscriptionId >= 0) {
            subscriptionId
        } else {
            defaultSmsSubscriptionId()
        }
        if (targetSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && targetSubId >= 0) {
            createBoundSmsManager(app, targetSubId)?.let { return it }
        }
        val fallback = defaultSmsManager(app)
        logRoute("defaultSmsManager", targetSubId, fallback)
        return fallback
    }

    @Suppress("DEPRECATION")
    private fun createBoundSmsManager(context: Context, targetSubId: Int): SmsManager? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val created = runCatching {
                context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(targetSubId)
            }.getOrNull()
            if (created != null) {
                logRoute("createForSubscriptionId(SIM1)", targetSubId, created)
                return created
            }
        }
        val legacy = runCatching { SmsManager.getSmsManagerForSubscriptionId(targetSubId) }.getOrNull()
        if (legacy != null) {
            logRoute("getSmsManagerForSubscriptionId(SIM1)", targetSubId, legacy)
            return legacy
        }
        return null
    }

    @Suppress("DEPRECATION")
    fun defaultSmsManager(context: Context): SmsManager {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sys = runCatching { context.getSystemService(SmsManager::class.java) }.getOrNull()
            if (sys != null) return sys
        }
        return SmsManager.getDefault()
    }

    private fun readActiveSubscriptionsOrNull(
        context: Context,
        providedMgr: SubscriptionManager? = null
    ): List<SubscriptionInfo>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val mgr = providedMgr ?: runCatching {
            context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        }.getOrNull() ?: return null
        return runCatching { mgr.activeSubscriptionInfoList }.getOrNull()
    }

    private fun checkSim1HardwareState(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val tm = runCatching { context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager }.getOrNull()
            ?: return null
        val state = runCatching { tm.getSimState(SIM1_SLOT_INDEX) }.getOrDefault(TelephonyManager.SIM_STATE_UNKNOWN)
        return when (state) {
            TelephonyManager.SIM_STATE_ABSENT ->
                "الشريحة 1 (SIM 1) غير موجودة في الجهاز؛ تم إيقاف الإرسال ومنع التحويل إلى الشريحة 2"
            TelephonyManager.SIM_STATE_PIN_REQUIRED,
            TelephonyManager.SIM_STATE_PUK_REQUIRED,
            TelephonyManager.SIM_STATE_NETWORK_LOCKED ->
                "الشريحة 1 (SIM 1) مقفلة (PIN/PUK)؛ تم إيقاف الإرسال ومنع التحويل إلى الشريحة 2"
            TelephonyManager.SIM_STATE_PERM_DISABLED,
            TelephonyManager.SIM_STATE_CARD_IO_ERROR,
            TelephonyManager.SIM_STATE_CARD_RESTRICTED ->
                "الشريحة 1 (SIM 1) معطّلة أو غير صالحة للإرسال؛ تم إيقاف الإرسال ومنع التحويل إلى الشريحة 2"
            else -> null
        }
    }

    private fun checkSingleSimHardwareState(context: Context): String? {
        val tm = runCatching { context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager }.getOrNull()
            ?: return null
        val state = runCatching { tm.simState }.getOrDefault(TelephonyManager.SIM_STATE_UNKNOWN)
        return when (state) {
            TelephonyManager.SIM_STATE_ABSENT ->
                "الشريحة 1 (SIM 1) غير موجودة في الجهاز؛ تعذر الإرسال"
            TelephonyManager.SIM_STATE_PIN_REQUIRED,
            TelephonyManager.SIM_STATE_PUK_REQUIRED,
            TelephonyManager.SIM_STATE_NETWORK_LOCKED ->
                "الشريحة 1 (SIM 1) مقفلة (PIN/PUK)؛ تعذر الإرسال"
            TelephonyManager.SIM_STATE_PERM_DISABLED,
            TelephonyManager.SIM_STATE_CARD_IO_ERROR,
            TelephonyManager.SIM_STATE_CARD_RESTRICTED ->
                "الشريحة 1 (SIM 1) معطّلة أو غير جاهزة للإرسال"
            else -> null
        }
    }

    private fun logRoute(api: String, requestedSubId: Int, manager: SmsManager) {
        runCatching {
            val actualSubId = manager.subscriptionId
            Log.i(TAG, "SmsManager via $api: requestedSubId=$requestedSubId actualSubId=$actualSubId")
        }
    }

    private fun readIntExtraCompat(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is Long -> raw.toInt()
        is Short -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }

    fun label(sim: Int = DEFAULT_SIM): String = "الشريحة 1 (SIM 1)"
}
