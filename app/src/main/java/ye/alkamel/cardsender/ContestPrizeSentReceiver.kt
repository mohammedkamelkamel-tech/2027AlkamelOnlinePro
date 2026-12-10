package ye.alkamel.cardsender

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.util.Log
import java.util.concurrent.Executors

/**
 * Confirms SMS delivery for «المسابقة والجوائز» prize cards even when the app UI is closed.
 * Supports multipart SMS safely and finalizes OperationLog, ContestManager ledger, and low-stock alerts.
 */
class ContestPrizeSentReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AlKamelContest"
        const val EXTRA_QUESTION_ID = "contest_question_id"
        const val EXTRA_ENTRY_ID = "contest_entry_id"
        const val EXTRA_PART_INDEX = "contest_part_index"
        const val EXTRA_PART_COUNT = "contest_part_count"
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val questionId = intent.getStringExtra(EXTRA_QUESTION_ID)?.trim().orEmpty()
        val entryId = intent.getStringExtra(EXTRA_ENTRY_ID)?.trim().orEmpty()
        if (questionId.isBlank() || entryId.isBlank()) return
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val sendResultCode = resultCode
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            CardStore.initializeFiles(app)
            handleSentCallback(app, questionId, entryId, partIndex, partCount, sendResultCode)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:contest_prize_sent", 15_000L)
            try {
                CardStore.initializeFiles(app)
                handleSentCallback(app, questionId, entryId, partIndex, partCount, sendResultCode)
            } catch (e: Exception) {
                Log.e(TAG, "ContestPrizeSentReceiver callback error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    internal fun handleSentCallback(
        context: Context,
        questionId: String,
        entryId: String,
        partIndex: Int,
        partCount: Int,
        sendResultCode: Int
    ) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(StorageConstants.PREF_CONTEST_SMS_PARTS, Context.MODE_PRIVATE)
        val key = "parts_$entryId"
        val received = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()

        if (partCount < 1 || partIndex !in 0 until partCount) {
            prefs.edit().remove(key).commit()
            ContestManager.finishPrizeDelivery(
                context = app,
                questionId = questionId,
                entryId = entryId,
                success = false,
                errorReason = "تعذر التحقق من أجزاء رسالة الجائزة",
                hadEarlierConfirmedParts = received.isNotEmpty()
            )
            return
        }

        if (sendResultCode != Activity.RESULT_OK) {
            val hadEarlier = received.isNotEmpty()
            prefs.edit().remove(key).commit()
            val reason = when (sendResultCode) {
                SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "فشل إرسال SMS الجائزة (خطأ عام)"
                SmsManager.RESULT_ERROR_NO_SERVICE -> "فشل إرسال SMS الجائزة: لا توجد خدمة شبكة"
                SmsManager.RESULT_ERROR_NULL_PDU -> "فشل إرسال SMS الجائزة: بيانات غير صالحة"
                SmsManager.RESULT_ERROR_RADIO_OFF -> "فشل إرسال SMS الجائزة: الشبكة متوقفة"
                else -> "فشل إرسال SMS الجائزة (رمز $sendResultCode)"
            }
            ContestManager.finishPrizeDelivery(
                context = app,
                questionId = questionId,
                entryId = entryId,
                success = false,
                errorReason = reason,
                hadEarlierConfirmedParts = hadEarlier
            )
            return
        }

        if (!received.add(partIndex.toString())) return
        if (received.size < partCount) {
            prefs.edit().putStringSet(key, received).commit()
            return
        }
        prefs.edit().remove(key).commit()

        ContestManager.finishPrizeDelivery(
            context = app,
            questionId = questionId,
            entryId = entryId,
            success = true
        )
    }
}
