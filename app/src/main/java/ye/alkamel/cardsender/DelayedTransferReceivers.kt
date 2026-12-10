package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.Executors

interface DelayedTransferTransport {
    fun send(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        recordType: String,
        recordId: String
    ): CardSendResult
}

object DefaultDelayedTransferTransport : DelayedTransferTransport {
    override fun send(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        recordType: String,
        recordId: String
    ): CardSendResult {
        val targetSim = SimRouting.simFromSubscriptionId(context, subscriptionId) ?: SimRouting.SIM1
        return SmsDispatchEngine.submitTrackedSms(
            context = context,
            phone = phone,
            message = message,
            requestedSim = targetSim,
            providedSubscriptionId = subscriptionId,
            trackingId = "delayed:$recordType:$recordId",
            attempt = 0
        ) { partIndex, partCount, _ ->
            Intent(context, DelayedTransferSentReceiver::class.java).apply {
                action = "${StorageConstants.ACTION_PREFIX}.DELAYED_SMS_SENT.$recordType.$recordId.$partIndex"
                putExtra(DelayedTransferSentReceiver.EXTRA_RECORD_TYPE, recordType)
                putExtra(DelayedTransferSentReceiver.EXTRA_RECORD_ID, recordId)
                putExtra(DelayedTransferSentReceiver.EXTRA_PART_INDEX, partIndex)
                putExtra(DelayedTransferSentReceiver.EXTRA_PART_COUNT, partCount)
            }
        }
    }
}

object DelayedTransferSmsSender {
    @Volatile
    var transport: DelayedTransferTransport = DefaultDelayedTransferTransport

    fun sendCard(
        context: Context,
        phone: String,
        card: String,
        amount: Int,
        sim: Int,
        subscriptionId: Int,
        recordType: String,
        recordId: String
    ): CardSendResult {
        val savedTemplate = CardMessageTemplates.loadForSim(context, sim)
        val message = CardMessageTemplates.formatCardSms(savedTemplate, amount, card)
        return transport.send(context, phone, message, subscriptionId, recordType, recordId)
    }
}

/**
 * Confirms SMS delivery for cards sent from «الحوالات المتأخرة» (both immediate manual dispatch
 * and operator-approved second card) even when the app UI is closed.
 */
class DelayedTransferSentReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AlKamelDelayedTransfers"
        const val EXTRA_RECORD_TYPE = "delayed_record_type"
        const val EXTRA_RECORD_ID = "delayed_record_id"
        const val EXTRA_PART_INDEX = "delayed_part_index"
        const val EXTRA_PART_COUNT = "delayed_part_count"
        const val TYPE_MANUAL = "MANUAL"
        const val TYPE_ALLOWED_ALERT = "ALLOWED_ALERT"
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val recordType = intent.getStringExtra(EXTRA_RECORD_TYPE)?.trim().orEmpty()
        val recordId = intent.getStringExtra(EXTRA_RECORD_ID)?.trim().orEmpty()
        if (recordType.isBlank() || recordId.isBlank()) return
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val sendResultCode = resultCode
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            CardStore.initializeFiles(app)
            handleSentCallback(app, recordType, recordId, partIndex, partCount, sendResultCode)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:delayed_sms_sent", 15_000L)
            try {
                CardStore.initializeFiles(app)
                handleSentCallback(app, recordType, recordId, partIndex, partCount, sendResultCode)
            } catch (e: Exception) {
                Log.e(TAG, "DelayedTransferSentReceiver callback error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    internal fun handleSentCallback(
        context: Context,
        recordType: String,
        recordId: String,
        partIndex: Int,
        partCount: Int,
        sendResultCode: Int
    ) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(StorageConstants.PREF_DELAYED_SMS_PARTS, Context.MODE_PRIVATE)
        val key = "parts_${recordType}_$recordId"
        val received = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()

        if (partCount < 1 || partIndex !in 0 until partCount) {
            prefs.edit().remove(key).commit()
            finalizeRecord(app, recordType, recordId, false, "تعذر التحقق من أجزاء رسالة SMS")
            return
        }

        if (sendResultCode != Activity.RESULT_OK) {
            prefs.edit().remove(key).commit()
            val reason = when (sendResultCode) {
                SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "فشل إرسال SMS (خطأ عام)"
                SmsManager.RESULT_ERROR_NO_SERVICE -> "فشل إرسال SMS: لا توجد خدمة شبكة"
                SmsManager.RESULT_ERROR_NULL_PDU -> "فشل إرسال SMS: بيانات غير صالحة"
                SmsManager.RESULT_ERROR_RADIO_OFF -> "فشل إرسال SMS: الشبكة متوقفة"
                else -> "فشل إرسال SMS (رمز $sendResultCode)"
            }
            finalizeRecord(app, recordType, recordId, false, reason)
            return
        }

        if (!received.add(partIndex.toString())) return
        if (received.size < partCount) {
            prefs.edit().putStringSet(key, received).commit()
            return
        }
        prefs.edit().remove(key).commit()
        finalizeRecord(app, recordType, recordId, true, "")
    }

    private fun finalizeRecord(
        app: Context,
        recordType: String,
        recordId: String,
        success: Boolean,
        errorReason: String
    ) {
        when (recordType) {
            TYPE_MANUAL -> DelayedTransferManager.finishManualDispatchDelivery(app, recordId, success, errorReason)
            TYPE_ALLOWED_ALERT -> DelayedTransferManager.finishAllowedAlertDelivery(app, recordId, success, errorReason)
        }
    }
}

/**
 * Handles direct notification action buttons (e.g. «رفض إرسال كرت ثاني» right from the lockscreen
 * or notification shade without even opening the app).
 */
class DelayedTransferActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REJECT = "${StorageConstants.ACTION_PREFIX}.DELAYED_TRANSFER_REJECT"
        const val EXTRA_ALERT_ID = "delayed_alert_id"
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REJECT) return
        val alertId = intent.getStringExtra(EXTRA_ALERT_ID)?.trim().orEmpty()
        if (alertId.isBlank()) return
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            DelayedTransferManager.rejectAlert(app, alertId)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:delayed_action", 15_000L)
            try {
                DelayedTransferManager.rejectAlert(app, alertId)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }
}

/**
 * High-priority background system notification for «الحوالات المتأخرة».
 * Fires immediately with sound, vibration, and public lockscreen visibility even when the
 * screen is off or the app UI is completely closed (100% Google Play compliant — no
 * SYSTEM_ALERT_WINDOW or USE_FULL_SCREEN_INTENT).
 */
object DelayedTransferNotification {
    private const val CHANNEL_ID = StorageConstants.CHANNEL_DELAYED_TRANSFERS
    const val EXTRA_OPEN_DELAYED_ALERT_ID = "open_delayed_alert_id"

    private fun notificationIdFor(alertId: String): Int =
        62_000 + (alertId.hashCode() and 0x0FFF)

    fun notifyAlert(context: Context, alert: DelayedTransferAlert) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                CHANNEL_ID,
                "تنبيهات الحوالات المتأخرة (هام)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيه فوري عند وصول إشعار محفظة متأخر لمشترك تم صرف كرت له يدوياً مسبقاً"
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 350L, 180L, 350L)
                setSound(soundUri, audioAttrs)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }

        val openIntent = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DELAYED_ALERT_ID, alert.id)
        }
        val openPendingIntent = PendingIntent.getActivity(
            app,
            ("open_delayed:${alert.id}").hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rejectIntent = Intent(app, DelayedTransferActionReceiver::class.java).apply {
            action = DelayedTransferActionReceiver.ACTION_REJECT
            putExtra(DelayedTransferActionReceiver.EXTRA_ALERT_ID, alert.id)
        }
        val rejectPendingIntent = PendingIntent.getBroadcast(
            app,
            ("reject_delayed:${alert.id}").hashCode(),
            rejectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val elapsed = DelayedTransferManager.formatElapsedArabic(alert.delayMillis)
        val title = "⚠️ إشعار حوالة متأخر — تم إيقاف الصرف التلقائي"
        val shortText = "الرقم ${alert.phone} • ${alert.amount} ريال (متأخر $elapsed) — صُرف له كرت مسبقاً"
        val bigText = buildString {
            append("وصل إشعار من ${alert.senderLabel} بمبلغ ${alert.amount} ريال للرقم ${alert.phone} ")
            append("(${SimRouting.label(alert.sim)}) بعد $elapsed من الصرف اليدوي.\n")
            append("الكرت المصروف مسبقاً: ${alert.manualCard} (فئة ${alert.manualAmount} ريال).\n")
            append("تم منع إرسال كرت ثاني تلقائياً — اختر «رفض» أو افتح التطبيق للمراجعة والسماح فقط إذا كانت حوالة جديدة.")
        }

        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alkamel_service)
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(false)
            .setContentIntent(openPendingIntent)
            .addAction(0, "رفض إرسال كرت ثاني", rejectPendingIntent)
            .addAction(0, "مراجعة / سماح", openPendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(app).notify(notificationIdFor(alert.id), notification)
        }
    }

    fun cancel(context: Context, alertId: String) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(notificationIdFor(alertId))
        }
    }
}
