package ye.alkamel.cardsender

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.util.Log

import java.util.concurrent.Executors

/**
 * Confirms SMS delivery for Auto Wallet transfers.
 *
 * CRITICAL PROTECTION GUARANTEES:
 * 1. The card is NEVER deleted from CardStore inventory until Android confirms
 *    Activity.RESULT_OK for ALL parts of the SMS.
 * 2. Upon confirmed Activity.RESULT_OK, the card is immediately deleted from CardStore,
 *    permanently marked consumed in both CardStore's global ledger and AutoWallet's
 *    reservation table (so it can never be re-imported or re-sent), and recorded in sales.
 * 3. If SMS sending fails before any part succeeded, the card stays untouched in CardStore
 *    AND its IN_FLIGHT lock is cleanly released so it remains available.
 * 4. If a multipart SMS partially succeeded before a later part failed, the card stays in
 *    CardStore (never deleted without full confirmation) AND remains AMBIGUOUS_LOCKED so
 *    it can never be accidentally assigned to another transfer.
 * 5. Handles late confirmation callbacks even if an operation was previously reconciled to
 *    UNCONFIRMED during an app restart.
 */
class WalletSmsSentReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AlKamelAutoWallet"
        const val EXTRA_OPERATION_UID = "wallet_operation_uid"
        const val EXTRA_PART_INDEX = "wallet_part_index"
        const val EXTRA_PART_COUNT = "wallet_part_count"
        const val EXTRA_ATTEMPT = "wallet_sms_attempt"
        const val EXTRA_SIM = "wallet_sms_sim"
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "alkamel-wallet-sms-sent").apply { isDaemon = true }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val operationUid = intent.getStringExtra(EXTRA_OPERATION_UID)?.trim().orEmpty()
        if (operationUid.isBlank()) return
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val attempt = intent.getIntExtra(EXTRA_ATTEMPT, 0)
        val sendResultCode = resultCode
        val pendingResult = goAsync()
        if (pendingResult == null) {
            CardStore.initializeFiles(app)
            handleSentCallback(app, operationUid, partIndex, partCount, sendResultCode, attempt = attempt, allowAutoRetry = true)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:wallet_sms_sent", 15_000L)
            try {
                CardStore.initializeFiles(app)
                handleSentCallback(app, operationUid, partIndex, partCount, sendResultCode, attempt = attempt, allowAutoRetry = true)
            } catch (e: Exception) {
                Log.e(TAG, "WalletSmsSentReceiver callback error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    internal fun handleSentCallback(
        app: Context,
        operationUid: String,
        partIndex: Int,
        partCount: Int,
        sendResultCode: Int,
        attempt: Int = 0,
        allowAutoRetry: Boolean = false
    ) {
        var scheduleRetryAttempt: Int? = null

        synchronized(AutoWalletGate.lock) {
            AutoWalletDb(app).use { db ->
                val operation = db.getOperationByUid(operationUid) ?: return
                // Allow finalizing PENDING or reconciled UNCONFIRMED operations; ignore already-terminal states.
                if (operation.status != WalletOperationStatus.PENDING &&
                    operation.status != WalletOperationStatus.UNCONFIRMED
                ) {
                    return
                }

                val tracker = app.getSharedPreferences(StorageConstants.PREF_WALLET_SMS_PARTS, Context.MODE_PRIVATE)
                val partsKey = "parts_$operationUid"
                val previouslyConfirmedParts = tracker.getStringSet(partsKey, emptySet())?.toMutableSet() ?: mutableSetOf()

                if (partCount < 1 || partIndex !in 0 until partCount) {
                    tracker.edit().remove(partsKey).commit()
                    db.finalizeOperationFailure(
                        operationUid = operationUid,
                        failureReason = "فشل التحقق من أجزاء رسالة SMS؛ بقي الكرت في المخزون",
                        releaseCardLock = previouslyConfirmedParts.isEmpty()
                    )
                    return
                }

                if (sendResultCode != Activity.RESULT_OK) {
                    val hadConfirmedParts = previouslyConfirmedParts.isNotEmpty()
                    tracker.edit().remove(partsKey).commit()
                    val baseReason = SmsDispatchEngine.describeSendError(sendResultCode, operation.sim)

                    val canAutoRetry = allowAutoRetry &&
                        SmsDispatchEngine.autoRetryEnabled &&
                        !hadConfirmedParts &&
                        SmsDispatchEngine.isRetryableCallbackError(sendResultCode) &&
                        operation.status == WalletOperationStatus.PENDING &&
                        operation.subscriberPhone.isNotBlank() &&
                        operation.cardNumber.isNotBlank() &&
                        attempt < SmsDispatchEngine.MAX_AUTO_RETRIES

                    if (canAutoRetry) {
                        val nextAttempt = attempt + 1
                        val retryNote = "$baseReason — جاري إعادة الإرسال تلقائياً ($nextAttempt/${SmsDispatchEngine.MAX_AUTO_RETRIES})"
                        db.updatePendingRetryNote(operationUid, retryNote)
                        scheduleRetryAttempt = nextAttempt
                        Log.w(TAG, "Wallet SMS failed for $operationUid ($baseReason); scheduling auto-retry $nextAttempt/${SmsDispatchEngine.MAX_AUTO_RETRIES}")
                        return@synchronized
                    }

                    val isDefiniteNonTransmission = sendResultCode == SmsManager.RESULT_ERROR_NO_SERVICE ||
                        sendResultCode == SmsManager.RESULT_ERROR_RADIO_OFF ||
                        sendResultCode == SmsManager.RESULT_ERROR_NULL_PDU
                    val safeToReleaseLock = !hadConfirmedParts && isDefiniteNonTransmission
                    val reason = when {
                        hadConfirmedParts ->
                            "$baseReason — تم إرسال جزء سابق من الرسالة؛ بقي الكرت في المخزون وتم تجميده لمنع تكرار استخدامه"
                        !isDefiniteNonTransmission ->
                            "$baseReason — نتيجة الشبكة غير حاسمة؛ تم تجميد الكرت لمنع إرساله لمشترك آخر (يمكنك إعادة الإرسال الفوري)"
                        attempt > 0 ->
                            "$baseReason (بعد ${attempt + 1} محاولات إرسال) — يمكنك إعادة الإرسال الفوري من التطبيق"
                        else -> baseReason
                    }
                    // Card is NEVER deleted from CardStore on failure.
                    // Release lock ONLY on definite pre-transmission errors with zero confirmed parts;
                    // keep AMBIGUOUS_LOCKED on generic/unknown errors or partial multipart delivery.
                    db.finalizeOperationFailure(
                        operationUid = operationUid,
                        failureReason = reason,
                        releaseCardLock = safeToReleaseLock
                    )
                    Log.w(
                        TAG,
                        "Wallet SMS send failed for $operationUid: $reason (card preserved in stock, releaseLock=$safeToReleaseLock)"
                    )
                    return
                }

                // Wait for ALL multipart parts before finalizing and removing card from stock.
                if (!previouslyConfirmedParts.add(partIndex.toString())) return
                if (previouslyConfirmedParts.size < partCount) {
                    tracker.edit().putStringSet(partsKey, previouslyConfirmedParts).commit()
                    return
                }
                tracker.edit().remove(partsKey).commit()

                // Atomically transition operation -> SUCCESS and reservation -> CONSUMED.
                if (!db.finalizeOperationSuccess(operationUid)) return

                // SMS confirmed sent! NOW immediately remove the exact card from CardStore inventory,
                // permanently mark it consumed so it can never be re-imported or re-sent, and log the sale.
                if (operation.cardCategory > 0 && operation.cardNumber.isNotBlank()) {
                    CardStore.deleteCard(app, operation.cardCategory, operation.cardNumber, operation.sim)
                    CardStore.markCardPermanentlyConsumed(app, operation.cardNumber)
                    CardStore.recordSale(
                        app,
                        operation.cardCategory,
                        operation.subscriberPhone,
                        operation.cardNumber,
                        operation.sim
                    )
                    SaleCounter.recordConfirmed(app, operation.subscriberPhone)
                    val remaining = CardStore.count(app, operation.cardCategory, operation.sim)
                    StockNotification.notifyIfLow(app, operation.cardCategory, remaining, operation.sim)
                }

                Log.i(
                    TAG,
                    "Wallet SMS confirmed for ${operation.walletName}: ${operation.subscriberName} -> ${operation.cardCategory} (${operation.cardNumber})"
                )
            }
        }

        scheduleRetryAttempt?.let { nextAttempt ->
            val appCtx = app.applicationContext
            SmsDispatchEngine.scheduleRetry(appCtx, "alkamel:wallet_auto_retry", nextAttempt) {
                WalletTransferEngine.retryPendingOperation(appCtx, operationUid, nextAttempt)
            }
        }
    }
}
