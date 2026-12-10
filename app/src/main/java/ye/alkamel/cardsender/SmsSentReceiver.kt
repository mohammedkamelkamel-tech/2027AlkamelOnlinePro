package ye.alkamel.cardsender

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.util.Log

import java.util.concurrent.Executors

/** Completes a queued sale after Android reports the SMS send status. */
class SmsSentReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_QUEUE_ID = "queue_id"
        const val EXTRA_PART_INDEX = "part_index"
        const val EXTRA_PART_COUNT = "part_count"
        const val EXTRA_ATTEMPT = "sms_attempt"
        const val EXTRA_RESEND_OP_ID = "resend_op_id"
        const val EXTRA_RESEND_PHONE = "resend_phone"
        const val EXTRA_RESEND_CARD = "resend_card"
        const val EXTRA_RESEND_AMOUNT = "resend_amount"
        const val EXTRA_RESEND_SIM = "resend_sim"
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "alkamel-sms-sent").apply { isDaemon = true }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val resendOpId = intent.getStringExtra(EXTRA_RESEND_OP_ID)?.trim().orEmpty()
        val queueId = intent.getStringExtra(EXTRA_QUEUE_ID)?.trim().orEmpty()
        if (queueId.isBlank() && resendOpId.isBlank()) return
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val attempt = intent.getIntExtra(EXTRA_ATTEMPT, 0)
        val simHint = intent.getIntExtra(EXTRA_RESEND_SIM, SimRouting.SIM1)
        val resendPhone = intent.getStringExtra(EXTRA_RESEND_PHONE).orEmpty()
        val resendCard = intent.getStringExtra(EXTRA_RESEND_CARD).orEmpty()
        val resendAmount = intent.getIntExtra(EXTRA_RESEND_AMOUNT, 0)
        val sendResultCode = resultCode
        val app = context.applicationContext
        val pendingResult = goAsync()
        val runBlock = {
            CardStore.initializeFiles(app)
            if (resendOpId.isNotBlank()) {
                handleDirectResendCallback(
                    context = app,
                    operationId = resendOpId,
                    phone = resendPhone,
                    card = resendCard,
                    amount = resendAmount,
                    sim = simHint,
                    partIndex = partIndex,
                    partCount = partCount,
                    sendResultCode = sendResultCode
                )
            } else {
                handleSentCallback(
                    context = app,
                    queueId = queueId,
                    partIndex = partIndex,
                    partCount = partCount,
                    sendResultCode = sendResultCode,
                    drainSynchronously = true,
                    attempt = attempt,
                    allowAutoRetry = true
                )
            }
        }
        if (pendingResult == null) {
            runBlock()
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:sms_sent", 15_000L)
            try {
                runBlock()
            } catch (e: Exception) {
                Log.e("AlKamelCardSender", "SmsSentReceiver callback error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    internal fun handleDirectResendCallback(
        context: Context,
        operationId: String,
        phone: String,
        card: String,
        amount: Int,
        sim: Int,
        partIndex: Int,
        partCount: Int,
        sendResultCode: Int
    ) {
        val app = context.applicationContext
        val tracker = app.getSharedPreferences(StorageConstants.PREF_SMS_SENT_PARTS, Context.MODE_PRIVATE)
        val key = "resend_$operationId"
        if (sendResultCode != android.app.Activity.RESULT_OK) {
            tracker.edit().remove(key).commit()
            val reason = SmsDispatchEngine.describeSendError(sendResultCode, sim)
            OperationLog.updateStatus(app, operationId, "FAILED", "فشل إعادة الإرسال الفوري: $reason")
            Log.e("AlKamelCardSender", "Direct resend failed for op $operationId: $reason")
            return
        }
        val received = tracker.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (!received.add(partIndex.toString())) return
        if (received.size < partCount.coerceAtLeast(1)) {
            tracker.edit().putStringSet(key, received).commit()
            return
        }
        tracker.edit().remove(key).commit()
        if (amount > 0 && card.isNotBlank() && phone.isNotBlank()) {
            CardStore.deleteCard(app, amount, card, sim)
            CardStore.markCardPermanentlyConsumed(app, card)
            val alreadyRecorded = CardStore.sales(app, sim).any { it.card == card }
            if (!alreadyRecorded) {
                CardStore.recordSale(app, amount, phone, card, sim)
                SaleCounter.recordConfirmed(app, phone)
            }
        }
        OperationLog.updateStatus(app, operationId, "SUCCESS", "تمت إعادة إرسال الكرت بنجاح عبر ${SimRouting.label(sim)}")
        Log.i("AlKamelCardSender", "Direct resend confirmed for op $operationId (card=$card)")
    }

    internal fun handleSentCallback(
        context: Context,
        queueId: String,
        partIndex: Int,
        partCount: Int,
        sendResultCode: Int,
        drainSynchronously: Boolean = false,
        attempt: Int = 0,
        allowAutoRetry: Boolean = false
    ) {
        val app = context.applicationContext
        val tracker = app.getSharedPreferences(StorageConstants.PREF_SMS_SENT_PARTS, Context.MODE_PRIVATE)
        val key = "parts_$queueId"
        val pendingRow = PendingQueue.findById(app, queueId)
        val effectiveSim = pendingRow?.sim ?: SimRouting.SIM1

        // Ignore stale callbacks from an older attempt if a newer retry is already active.
        if (pendingRow != null && attempt < pendingRow.smsAttempt) {
            Log.w("AlKamelCardSender", "Ignoring stale SMS callback attempt=$attempt for queue=$queueId (current=${pendingRow.smsAttempt})")
            return
        }

        if (partCount < 1 || partIndex !in 0 until partCount) {
            tracker.edit().remove(key).commit()
            val reason = "تعذر التحقق من أجزاء رسالة SMS؛ تحقق من الرسائل قبل إعادة المحاولة"
            PendingQueue.markForReview(app, queueId, reason)
            OperationLog.markQueueReview(app, queueId, reason)
            drainNextQueued(app, drainSynchronously)
            return
        }
        if (sendResultCode != android.app.Activity.RESULT_OK) {
            val previouslyConfirmed = tracker.getStringSet(key, emptySet())?.toSet().orEmpty()
            val hadEarlierConfirmedParts = previouslyConfirmed.isNotEmpty()
            tracker.edit().remove(key).commit()
            val baseReason = SmsDispatchEngine.describeSendError(sendResultCode, effectiveSim)

            val effectiveAttempt = if (pendingRow != null) maxOf(attempt, pendingRow.smsAttempt) else attempt
            val canAutoRetry = allowAutoRetry &&
                SmsDispatchEngine.autoRetryEnabled &&
                !hadEarlierConfirmedParts &&
                SmsDispatchEngine.isRetryableCallbackError(sendResultCode) &&
                pendingRow != null &&
                pendingRow.state == "PROCESSING" &&
                effectiveAttempt < SmsDispatchEngine.MAX_AUTO_RETRIES

            if (canAutoRetry) {
                val nextAttempt = effectiveAttempt + 1
                val retryReason = "$baseReason — جاري إعادة الإرسال تلقائياً ($nextAttempt/${SmsDispatchEngine.MAX_AUTO_RETRIES})"
                if (PendingQueue.scheduleAutoRetry(app, queueId, retryReason, nextAttempt)) {
                    OperationLog.markQueueRetry(app, queueId, retryReason)
                    SmsDispatchEngine.scheduleRetry(app, "alkamel:queue_callback_retry", nextAttempt) {
                        CardQueueProcessor.processBlocking(app)
                    }
                    CardQueueFlushWorker.schedule(app)
                    Log.w("AlKamelCardSender", "SMS callback failed for $queueId ($baseReason); scheduled auto-retry $nextAttempt/${SmsDispatchEngine.MAX_AUTO_RETRIES}")
                    return
                }
            }

            val finalReason = when {
                hadEarlierConfirmedParts ->
                    "$baseReason — تم إرسال جزء سابق من الرسالة؛ تحقق قبل إعادة الإرسال الفوري"
                pendingRow != null && pendingRow.smsAttempt > 0 ->
                    "$baseReason (بعد ${pendingRow.smsAttempt + 1} محاولات إرسال) — يمكنك إعادة الإرسال الفوري من التطبيق"
                else -> baseReason
            }
            PendingQueue.markForReview(app, queueId, finalReason)
            OperationLog.markQueueReview(app, queueId, finalReason)
            Log.e("AlKamelCardSender", "SMS callback failed for $queueId: $finalReason")
            // REVIEW rows are never replayed automatically; allow later independent rows to proceed.
            drainNextQueued(app, drainSynchronously)
            return
        }

        if (PendingQueue.pending(app).none { it.id == queueId && it.state == "PROCESSING" }) return
        // Multipart SMS can produce one successful callback per part. Complete only
        // after every part has succeeded; never label a successfully sent multipart
        // message as failed merely because it contains multiple parts.
        val received = tracker.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (!received.add(partIndex.toString())) return // duplicate callback: idempotent
        if (received.size < partCount) {
            tracker.edit().putStringSet(key, received).commit()
            return
        }
        tracker.edit().remove(key).commit()
        val pending = PendingQueue.pending(app).firstOrNull { it.id == queueId && it.state == "PROCESSING" } ?: return
        val operation = OperationLog.pendingForQueue(app, queueId)
        val effectiveCard = operation?.card?.takeIf { it.isNotBlank() } ?: pending.allocatedCard
        try {
            if (pending.amount > 0 && effectiveCard.isNotBlank()) {
                CardStore.deleteCard(app, pending.amount, effectiveCard, pending.sim)
                CardStore.markCardPermanentlyConsumed(app, effectiveCard)
                CardStore.recordSale(app, pending.amount, pending.phone, effectiveCard, pending.sim)
                SaleCounter.recordConfirmed(app, pending.phone)
                val gifts = RewardManager.recordPurchaseAll(app, pending.phone, pending.amount, pending.sim, pending.subscriptionId)
                gifts.forEach { gift ->
                    if (!RewardGiftSender.send(app, gift)) {
                        Log.e("AlKamelCardSender", "Reward gift SMS submission failed for rule ${gift.ruleId}; purchase counter remains eligible")
                    }
                }
            }
            // Repayment is committed when the incoming transfer is allocated, not
            // when the remaining-card SMS callback arrives. Do not clear a newer loan here.
            SmsDedup.markProcessed(app, pending.fingerprint)
            if (operation != null) {
                val completionNote = when {
                    pending.creditSettled -> buildString {
                        if (pending.loanSettled) {
                            val deducted = (pending.originalAmount + pending.creditUsed - pending.amount - pending.creditSavedAfter).coerceAtLeast(0)
                            if (deducted > 0) append("سداد السلفة ($deducted ريال) • ")
                        }
                        when {
                            pending.originalAmount == 0 && pending.creditUsed > 0 -> {
                                append("صرف كرت ${pending.amount} ريال من الرصيد الدائن (${pending.creditUsed} ريال)")
                            }
                            pending.creditUsed > 0 -> {
                                append("تجميع رصيد دائن (${pending.creditUsed} ريال) + تحويل (${pending.originalAmount} ريال) -> صرف كرت ${pending.amount} ريال")
                            }
                            else -> {
                                append("صرف كرت ${pending.amount} ريال")
                            }
                        }
                        if (pending.creditSavedAfter > 0) {
                            append(" • الرصيد الدائن المتبقي: ${pending.creditSavedAfter} ريال")
                        } else if (pending.creditUsed > 0) {
                            append(" • الرصيد الدائن: 0 ريال")
                        }
                    }
                    pending.loanSettled -> {
                        val deducted = (pending.originalAmount - pending.amount).coerceAtLeast(0)
                        when {
                            pending.amount == 0 && pending.loanRemainingAfter > 0 ->
                                "خصم $deducted ريال من السلفة • المتبقي: ${pending.loanRemainingAfter} ريال"
                            pending.amount == 0 ->
                                "سداد كامل السلفة (خصم $deducted ريال)"
                            deducted > 0 ->
                                "خصم $deducted ريال وسداد كامل السلفة + إرسال كرت الفائض"
                            else -> ""
                        }
                    }
                    pending.smsAttempt > 0 -> "تم الإرسال بنجاح بعد إعادة المحاولة التلقائية (${pending.smsAttempt + 1})"
                    else -> ""
                }
                OperationLog.finish(app, operation.id, true, completionNote)
            }
            PendingQueue.remove(app, queueId)
            if (pending.amount > 0) {
                StockNotification.notifyIfLow(app, pending.amount, CardStore.count(app, pending.amount, pending.sim), pending.sim)
            }
            Log.i("AlKamelCardSender", "SMS send confirmed; queue removed: $queueId")
        } catch (e: Exception) {
            // SMS has already been accepted by Android. Never leave it eligible for replay.
            SmsDedup.markProcessed(app, pending.fingerprint)
            if (operation != null) OperationLog.finish(app, operation.id, true, "تم تأكيد إرسال الرسالة، لكن تعذر إكمال التسجيل: ${e.message ?: "خطأ غير معروف"}")
            PendingQueue.remove(app, queueId)
            Log.e("AlKamelCardSender", "Post-send bookkeeping failed; queue safely removed", e)
        }
        drainNextQueued(app, drainSynchronously)
    }

    private fun drainNextQueued(app: Context, drainSynchronously: Boolean) {
        if (drainSynchronously) {
            CardQueueProcessor.processBlocking(app)
            if (ServiceControl.isEnabled(app) &&
                PendingQueue.pending(app).any { it.state == "QUEUED" || it.state == "RETRYABLE" }
            ) {
                CardQueueFlushWorker.schedule(app)
            }
        } else {
            CardQueueProcessor.process(app)
        }
    }
}
