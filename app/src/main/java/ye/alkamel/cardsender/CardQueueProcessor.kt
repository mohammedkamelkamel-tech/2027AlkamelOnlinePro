package ye.alkamel.cardsender

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

object CardQueueProcessor {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "alkamel-card-queue").apply { isDaemon = true }
    }

    fun process(context: Context) {
        val appContext = context.applicationContext
        executor.execute { processNow(appContext) }
    }

    /**
     * Runs the queue processor on the serialized queue executor and blocks the calling
     * background thread (e.g., BroadcastReceiver.goAsync() or WorkManager Worker) until
     * all eligible queued operations have been processed and submitted to Telephony.
     */
    fun processBlocking(context: Context) {
        val appContext = context.applicationContext
        val future = executor.submit { processNow(appContext) }
        try {
            future.get()
        } catch (e: Exception) {
            android.util.Log.e("AlKamelCardSender", "Blocking queue processing interrupted", e)
        }
    }

    /** Synchronous entry point for deterministic Robolectric testing and internal worker execution. */
    internal fun processNow(context: Context) {
        CardStore.initializeFiles(context)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return
        val deferredRetryIds = mutableSetOf<String>()
        while (true) {
            val servicesEnabled = ServiceControl.isEnabled(context)
            val pending = PendingQueue.nextForProcessing(context, servicesEnabled, deferredRetryIds) ?: return
            if (SmsDedup.wasProcessed(context, pending.fingerprint)) {
                PendingQueue.remove(context, pending.id)
                continue
            }
            // Persist the in-flight state before touching inventory or sending SMS.
            // If Android kills the process, this transaction will require manual review
            // instead of silently consuming a second card on the next launch.
            if (!PendingQueue.markProcessing(context, pending.id)) return

            var deliveryAmount = pending.amount
            var card: String? = null
            var suffix = ""
            var repaymentApplied = pending.loanSettled
            var deductedLoanAmount = (pending.originalAmount - pending.amount).takeIf { it > 0 } ?: 0
            var remainingLoanAfter = pending.loanRemainingAfter.coerceAtLeast(0)
            var creditSettledAlready = pending.creditSettled
            var remainingCreditAfter = pending.creditSavedAfter.coerceAtLeast(0)

            if (pending.loanSettled) {
                val effectiveDeducted = if (pending.creditSettled) {
                    (pending.originalAmount + pending.creditUsed - pending.amount - pending.creditSavedAfter).coerceAtLeast(0)
                } else {
                    deductedLoanAmount.takeIf { it > 0 } ?: LoanManager.LOAN_AMOUNT
                }
                deductedLoanAmount = effectiveDeducted
                // A previous attempt already computed and persisted the deduction. Reconcile the ledger
                // idempotently before retrying SMS delivery; never deduct a second time.
                val reconciled = LoanManager.applyDeductionForReference(
                    context = context,
                    phone = pending.phone,
                    refId = pending.id,
                    purchaseAmount = effectiveDeducted
                )
                if (!reconciled.applied) {
                    val reason = "تم تسجيل خصم السلفة في الحوالة لكن تعذر تحديث سجل السداد؛ تمت إحالة العملية للمراجعة"
                    PendingQueue.markForReview(context, pending.id, reason)
                    OperationLog.markQueueReview(context, pending.id, reason)
                    continue
                }
                remainingLoanAfter = if (reconciled.alreadyApplied) remainingLoanAfter else reconciled.remainingAmount
                if (deliveryAmount > 0 && deductedLoanAmount > 0) {
                    suffix = LoanManager.buildRepaymentCardSuffix(deductedLoanAmount, pending.creditSavedAfter)
                }
            } else if (creditSettledAlready && pending.creditSavedAfter > 0 && deliveryAmount > 0) {
                suffix = SubscriberCreditManager.buildCreditCardSuffix(
                    context = context,
                    remainingCredit = pending.creditSavedAfter,
                    phone = pending.phone,
                    cardAmount = deliveryAmount
                )
            } else if (!creditSettledAlready) {
                val activeLoan = LoanManager.active(context, pending.phone)
                if (activeLoan != null) {
                    val remainingBefore = activeLoan.effectiveRemaining.takeIf { it > 0 } ?: activeLoan.amount
                    if (activeLoan.status == "SETTLING") {
                        // Migrate a settlement started by a previous version: it had
                        // already reduced the queue amount before reserving the loan.
                        if (activeLoan.card == "SETTLE:${pending.id}" &&
                            PendingQueue.markLegacyLoanSettlementApplied(context, pending.id) &&
                            LoanManager.markPaidForQueue(context, pending.phone, pending.id)
                        ) {
                            repaymentApplied = true
                            deductedLoanAmount = remainingBefore
                            remainingLoanAfter = 0
                            deliveryAmount = pending.amount
                            suffix = LoanManager.buildRepaymentCardSuffix(deductedLoanAmount)
                        } else {
                            val reason = "توجد عملية سداد سلفة قديمة لا تطابق هذه الحوالة؛ تمت إحالة العملية للمراجعة لمنع الخصم المكرر"
                            PendingQueue.markForReview(context, pending.id, reason)
                            OperationLog.markQueueReview(context, pending.id, reason)
                            continue
                        }
                    } else {
                        // Automatic partial OR full deduction:
                        // - If purchase < remaining: deduct purchaseAmount, keep loan ACTIVE with new remaining balance, deliveryAmount = 0.
                        // - If purchase == remaining: deduct full remaining, mark loan PAID, deliveryAmount = 0.
                        // - If purchase > remaining: deduct full remaining, mark loan PAID, surplus = purchase - remaining.
                        val deducted = minOf(pending.amount, remainingBefore)
                        val newRemaining = (remainingBefore - deducted).coerceAtLeast(0)
                        deliveryAmount = (pending.amount - deducted).coerceAtLeast(0)

                        // Save net delivery amount + remaining balance + settled marker atomically in the queue first.
                        // Any retry will resume safely and can never deduct twice.
                        if (!PendingQueue.applyLoanSettlement(context, pending.id, deliveryAmount, newRemaining)) {
                            val reason = "تعذر حفظ خصم السلفة بشكل آمن؛ تمت إحالة الحوالة للمراجعة"
                            PendingQueue.markForReview(context, pending.id, reason)
                            OperationLog.markQueueReview(context, pending.id, reason)
                            continue
                        }
                        val outcome = LoanManager.applyDeductionForReference(
                            context = context,
                            phone = pending.phone,
                            refId = pending.id,
                            purchaseAmount = deducted
                        )
                        if (!outcome.applied) {
                            val reason = "تم حفظ خصم السلفة لكن تعذر تثبيت التحديث في سجل السلف؛ تمت إحالة العملية للمراجعة"
                            PendingQueue.markForReview(context, pending.id, reason)
                            OperationLog.markQueueReview(context, pending.id, reason)
                            continue
                        }
                        repaymentApplied = true
                        deductedLoanAmount = outcome.deductedAmount
                        remainingLoanAfter = outcome.remainingAmount
                        if (deliveryAmount > 0) {
                            suffix = LoanManager.buildRepaymentCardSuffix(deductedLoanAmount)
                        }
                    }
                }
            }

            // Partial & Surplus Credit Balance Accumulation + Automatic Card Completion:
            // Applies whenever there is no remaining active loan and transferAfterLoan > 0, AND either:
            // 1) A loan was just settled with remaining surplus (repaymentApplied), OR
            // 2) The subscriber already holds a saved partial/credit balance (priorCredit > 0), OR
            // 3) The available pool cannot yet cover any in-stock card category (bestCardAmount == null), OR
            // 4) The available pool covers an in-stock category with a positive leftover surplus (bestCardAmount < availablePool).
            // Normal exact-match transfers (priorCredit == 0, no loan, bestCardAmount == availablePool)
            // skip the credit flow completely so ZERO subscriber credit is created on normal card sales.
            val normalizedSim = SimRouting.normalizeSim(pending.sim)
            if (!creditSettledAlready) {
                val priorCredit = SubscriberCreditManager.balance(context, pending.phone)
                val transferAfterLoan = deliveryAmount.coerceAtLeast(0)
                val availablePool = priorCredit + transferAfterLoan
                val bestCardAmount = if (remainingLoanAfter == 0 && transferAfterLoan > 0 && availablePool > 0) {
                    SubscriberCreditManager.findBestDeliverableCategory(
                        context = context,
                        availableAmount = availablePool,
                        sim = normalizedSim,
                        allowLowerCategory = priorCredit > 0
                    )
                } else {
                    null
                }
                val inCreditFlow = remainingLoanAfter == 0 &&
                    transferAfterLoan > 0 &&
                    (repaymentApplied || priorCredit > 0 || bestCardAmount == null || bestCardAmount < availablePool)

                if (inCreditFlow && availablePool > 0) {
                    if (bestCardAmount == null) {
                        // Accumulated pool does not yet match any available in-stock card denomination:
                        // save transferAfterLoan into SubscriberCreditManager immediately and remove from PendingQueue.
                        val creditNote = when {
                            repaymentApplied ->
                                "سداد السلفة ($deductedLoanAmount ريال) وحفظ فائض $transferAfterLoan ريال كرصيد دائن (الإجمالي: $availablePool ريال)"
                            priorCredit > 0 ->
                                "تجميع رصيد جزئي: إضافة $transferAfterLoan ريال إلى الرصيد السابق ($priorCredit ريال) • الرصيد المتراكم: $availablePool ريال (بانتظار اكتمال فئة كرت متاحة)"
                            else ->
                                "حفظ مبلغ جزئي $transferAfterLoan ريال كرصيد معلّق للمشترك (الرصيد المتراكم: $availablePool ريال) • بانتظار اكتمال فئة كرت متاحة"
                        }
                        val creditOutcome = SubscriberCreditManager.addCreditForReference(
                            context = context,
                            phone = pending.phone,
                            refId = pending.id,
                            surplusAmount = transferAfterLoan,
                            sim = normalizedSim,
                            note = creditNote
                        )
                        if (!creditOutcome.applied) {
                            val reason = "تعذر حفظ الرصيد الدائن للمشترك؛ تمت إحالة العملية للمراجعة"
                            PendingQueue.markForReview(context, pending.id, reason)
                            OperationLog.markQueueReview(context, pending.id, reason)
                            continue
                        }
                        if (repaymentApplied) {
                            val opLogNote = "سداد السلفة ($deductedLoanAmount ريال) وحفظ فائض $transferAfterLoan ريال كرصيد دائن (الرصيد الدائن: ${creditOutcome.newBalance} ريال) • بدون إرسال SMS"
                            val opId = OperationLog.start(context, pending.originalAmount, pending.phone, "", pending.id, normalizedSim)
                            OperationLog.finish(context, opId, true, opLogNote)
                        } else {
                            // Optional one-time unavailable-card notice for low-value transfers if enabled by operator.
                            if (pending.originalAmount < 500 && UnavailableCardManager.isEnabled(context)) {
                                UnavailableCardManager.sendOnce(
                                    context,
                                    pending.phone,
                                    creditOutcome.newBalance,
                                    normalizedSim,
                                    pending.subscriptionId,
                                    pending.originalAmount
                                )
                            }
                            val reviewReason = buildString {
                                if (priorCredit > 0) {
                                    append("تم تجميع مبلغ جزئي $transferAfterLoan ريال مع الرصيد السابق ($priorCredit ريال) — الرصيد المتراكم للمشترك: ${creditOutcome.newBalance} ريال")
                                } else {
                                    append("تم حفظ مبلغ جزئي $transferAfterLoan ريال كرصيد معلّق للمشترك — الرصيد المتراكم: ${creditOutcome.newBalance} ريال")
                                }
                                append(" • لم يُصرف كرت بعد لأن المبلغ (${creditOutcome.newBalance} ريال) لا يستوفي فئة كرت متوفرة في مخزون ${SimRouting.label(normalizedSim)}؛ سيتم التجميع والصرف تلقائياً عبر ${SimRouting.label(SimRouting.SIM1)} عند اكتمال فئة متوفرة")
                            }
                            OperationLog.review(context, pending.originalAmount, pending.phone, reviewReason, "", normalizedSim)
                        }
                        SmsDedup.markProcessed(context, pending.fingerprint)
                        PendingQueue.remove(context, pending.id)
                        android.util.Log.i(
                            "AlKamelCardSender",
                            "Partial/surplus amount saved as subscriber credit (no pending): phone=${pending.phone} added=$transferAfterLoan newBalance=${creditOutcome.newBalance} loanRepaid=$repaymentApplied"
                        )
                        continue
                    } else {
                        // Combined pool completes an available card denomination (e.g. 50 saved + 50 new = 100 card).
                        // Verify SIM route before consuming credit balance or inventory.
                        val preRoute = SimRouting.resolveForSending(context, SimRouting.SIM1)
                        if (!preRoute.isValid) {
                            val reason = preRoute.errorMessage ?: "تعذر تحديد ${SimRouting.label(SimRouting.SIM1)} بدقة؛ لم يتم الإرسال"
                            PendingQueue.markForReview(context, pending.id, reason)
                            OperationLog.markQueueReview(context, pending.id, reason, pending.originalAmount, pending.phone, SimRouting.SIM1)
                            continue
                        }
                        val leftoverCredit = (availablePool - bestCardAmount).coerceAtLeast(0)
                        val settleNote = buildString {
                            if (repaymentApplied) {
                                append("سداد السلفة ($deductedLoanAmount ريال) + ")
                            }
                            if (priorCredit > 0) {
                                append("تجميع رصيد دائن ($priorCredit ريال) + تحويل ($transferAfterLoan ريال) -> صرف كرت $bestCardAmount ريال")
                            } else {
                                append("صرف كرت $bestCardAmount ريال")
                            }
                            if (leftoverCredit > 0) {
                                append(" • فائض محفوظ: $leftoverCredit ريال")
                            }
                        }
                        if (!PendingQueue.applyCreditSettlement(context, pending.id, bestCardAmount, priorCredit, leftoverCredit)) {
                            val reason = "تعذر حفظ تسوية الرصيد الدائن في الطابور؛ تمت إحالة العملية للمراجعة"
                            PendingQueue.markForReview(context, pending.id, reason)
                            OperationLog.markQueueReview(context, pending.id, reason)
                            continue
                        }
                        if (priorCredit > 0 || leftoverCredit > 0) {
                            val settled = SubscriberCreditManager.settleCombinedForReference(
                                context = context,
                                phone = pending.phone,
                                refId = pending.id,
                                transferAfterLoan = transferAfterLoan,
                                deliveredCardAmount = bestCardAmount,
                                sim = preRoute.sim,
                                note = settleNote
                            )
                            if (!settled.applied) {
                                val reason = "تعذر تحديث رصيد المشترك الدائن؛ تمت إحالة العملية للمراجعة"
                                PendingQueue.markForReview(context, pending.id, reason)
                                OperationLog.markQueueReview(context, pending.id, reason)
                                continue
                            }
                        }
                        deliveryAmount = bestCardAmount
                        creditSettledAlready = true
                        remainingCreditAfter = leftoverCredit
                        suffix = if (repaymentApplied) {
                            LoanManager.buildRepaymentCardSuffix(deductedLoanAmount, leftoverCredit)
                        } else {
                            SubscriberCreditManager.buildCreditCardSuffix(
                                context = context,
                                remainingCredit = leftoverCredit,
                                phone = pending.phone,
                                cardAmount = bestCardAmount
                            )
                        }
                    }
                }
            }

            val simRoute = SimRouting.resolveForSending(context, SimRouting.SIM1)
            if (!simRoute.isValid) {
                val reason = simRoute.errorMessage ?: "تعذر تحديد ${SimRouting.label(SimRouting.SIM1)} بدقة؛ لم يتم الإرسال"
                PendingQueue.markForReview(context, pending.id, reason)
                OperationLog.markQueueReview(context, pending.id, reason, pending.originalAmount, pending.phone, SimRouting.SIM1)
                continue
            }
            val effectiveSim = simRoute.sim
            val effectiveSubId = simRoute.subscriptionId

            if (deliveryAmount == 0 && repaymentApplied &&
                !SalafniMessageTemplates.isLoanDeductionNoticeEnabled(context, remainingLoanAfter)
            ) {
                val quietNote = if (remainingLoanAfter > 0) {
                    "تم خصم $deductedLoanAmount ريال من السلفة (المتبقي: $remainingLoanAfter ريال) • بدون إرسال SMS (الصيغة معطّلة)"
                } else {
                    "تم سداد كامل السلفة ($deductedLoanAmount ريال) • بدون إرسال SMS (الصيغة معطّلة)"
                }
                val opId = OperationLog.start(context, deductedLoanAmount, pending.phone, "", pending.id, effectiveSim)
                OperationLog.finish(context, opId, true, quietNote)
                SmsDedup.markProcessed(context, pending.fingerprint)
                PendingQueue.remove(context, pending.id)
                android.util.Log.i("AlKamelCardSender", "Skipped disabled Salafni deduction notice SMS for queue ${pending.id}")
                continue
            }

            if (deliveryAmount > 0 && repaymentApplied && deductedLoanAmount > 0 &&
                !SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CARD_WITH_LOAN_DEDUCTION)
            ) {
                val reason = "تم خصم السلفة $deductedLoanAmount ريال، لكن صيغة «إرسال الكرت وخصم السلفة بنفس الوقت» معطّلة — لم تُرسل رسالة الكرت ($deliveryAmount ريال) تلقائياً"
                PendingQueue.markForReview(context, pending.id, reason)
                OperationLog.markQueueReview(context, pending.id, reason)
                android.util.Log.i("AlKamelCardSender", "Skipped disabled CARD_WITH_LOAN_DEDUCTION SMS for queue ${pending.id}")
                continue
            }

            if (deliveryAmount > 0) {
                // Reuse the exact card already dispensed for this queue item on retries/resends;
                // never draw a second card from stock when an earlier SMS attempt merely failed to transmit.
                card = pending.allocatedCard.takeIf { it.isNotBlank() }
                    ?: CardStore.takeFirstCard(context, deliveryAmount, effectiveSim)?.also { drawn ->
                        PendingQueue.attachAllocatedCard(context, pending.id, drawn)
                    }
                if (card == null) {
                    if (pending.originalAmount < 500 && UnavailableCardManager.isEnabled(context)) {
                        UnavailableCardManager.sendOnce(
                            context,
                            pending.phone,
                            deliveryAmount,
                            effectiveSim,
                            effectiveSubId,
                            pending.originalAmount
                        )
                    }
                    val reason = if (repaymentApplied) {
                        "تم خصم السلفة $deductedLoanAmount ريال وتسجيل سدادها، لكن لا يوجد كرت متوفر لفئة $deliveryAmount ريال في المخزون"
                    } else {
                        "لا يوجد كرت متوفر في مخزون فئة $deliveryAmount ريال"
                    }
                    PendingQueue.markForReview(context, pending.id, reason)
                    OperationLog.markQueueReview(context, pending.id, reason)
                    continue
                }
            }

            val loggedAmount = if (deliveryAmount == 0 && repaymentApplied) deductedLoanAmount else deliveryAmount
            val attemptNote = if (pending.smsAttempt > 0) {
                "جاري إعادة إرسال SMS تلقائياً (محاولة ${pending.smsAttempt + 1}/${SmsDispatchEngine.MAX_AUTO_RETRIES + 1})"
            } else {
                ""
            }
            OperationLog.startOrReuseForQueue(context, loggedAmount, pending.phone, card.orEmpty(), pending.id, effectiveSim, attemptNote)
            val result = when {
                deliveryAmount == 0 && repaymentApplied -> {
                    val noticeText = LoanManager.buildDeductionNoticeSms(
                        context = context,
                        deductedAmount = deductedLoanAmount,
                        remainingAmount = remainingLoanAfter,
                        phone = pending.phone
                    )
                    CardSmsSender.sendNotice(context, pending.phone, noticeText, effectiveSubId, pending.id, effectiveSim, attempt = pending.smsAttempt)
                }
                deliveryAmount > 0 && repaymentApplied && deductedLoanAmount > 0 -> {
                    val combinedText = LoanManager.buildCardWithLoanDeductionSms(
                        context = context,
                        cardAmount = deliveryAmount,
                        cardNumber = card.orEmpty(),
                        deductedLoanAmount = deductedLoanAmount,
                        phone = pending.phone,
                        remainingCredit = remainingCreditAfter
                    )
                    CardSmsSender.sendNotice(context, pending.phone, combinedText, effectiveSubId, pending.id, effectiveSim, attempt = pending.smsAttempt)
                }
                else -> {
                    CardSmsSender.send(context, pending.phone, card.orEmpty(), deliveryAmount, effectiveSubId, pending.id, suffix, effectiveSim, attempt = pending.smsAttempt)
                }
            }
            if (result.success) {
                // SmsManager returning normally only means the request was accepted.
                // Keep the transaction PROCESSING until Android's sent callback arrives.
                // Schedule a 125s safety watchdog on real devices so a dropped OS callback
                // promptly transitions this row to REVIEW (never re-sent silently) and unblocks the queue.
                val appCtx = context.applicationContext
                SmsDispatchEngine.scheduleWatchdog(appCtx, "alkamel:queue_inflight_watchdog", 125_000L) {
                    if (PendingQueue.pending(appCtx).any { it.state == "PROCESSING" || it.state == "QUEUED" || it.state == "RETRYABLE" }) {
                        processBlocking(appCtx)
                    }
                }
                android.util.Log.i("AlKamelCardSender", "SMS submitted (attempt=${pending.smsAttempt + 1}); awaiting send callback for queue ${pending.id}")
                continue
            } else {
                val baseError = result.error.ifBlank { "تعذر إرسال رسالة SMS عبر ${SimRouting.label(effectiveSim)}" }
                if (SmsDispatchEngine.autoRetryEnabled && pending.smsAttempt < SmsDispatchEngine.MAX_AUTO_RETRIES) {
                    val nextAttempt = pending.smsAttempt + 1
                    val retryReason = "$baseError — جاري إعادة المحاولة تلقائياً ($nextAttempt/${SmsDispatchEngine.MAX_AUTO_RETRIES})"
                    if (PendingQueue.scheduleAutoRetry(context, pending.id, retryReason, nextAttempt)) {
                        OperationLog.markQueueRetry(context, pending.id, retryReason)
                        deferredRetryIds.add(pending.id)
                        val appCtx = context.applicationContext
                        SmsDispatchEngine.scheduleRetry(appCtx, "alkamel:queue_auto_retry", nextAttempt) {
                            processBlocking(appCtx)
                        }
                        CardQueueFlushWorker.schedule(appCtx)
                        android.util.Log.w("AlKamelCardSender", "Scheduled auto-retry $nextAttempt for queue ${pending.id}: $baseError")
                        continue
                    }
                }
                val reason = "فشل إرسال SMS (${SimRouting.label(effectiveSim)}): $baseError"
                PendingQueue.markForReview(context, pending.id, reason)
                OperationLog.markQueueReview(context, pending.id, reason)
                continue
            }
        }
    }

    /**
     * Immediately triggers resend for a queued/review sale while preserving any already-dispensed card.
     */
    fun resendQueueItemNow(context: Context, queueId: String): Boolean {
        val app = context.applicationContext
        val ok = PendingQueue.retryAfterReview(app, queueId)
        if (ok) {
            process(app)
        }
        return ok
    }

    /**
     * Immediately resends an already-dispensed card from [OperationLog] (when not in PendingQueue)
     * on the isolated per-SIM SMS dispatcher without ever drawing a new card from stock.
     */
    fun resendLoggedOperationNow(
        context: Context,
        op: Operation,
        onFinished: (CardSendResult) -> Unit = {}
    ) {
        val app = context.applicationContext
        if (op.phone.isBlank() || op.card.isBlank() || op.amount <= 0) {
            onFinished(CardSendResult(false, "بيانات الكرت أو رقم المشترك غير مكتملة لإعادة الإرسال"))
            return
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            onFinished(CardSendResult(false, "صلاحية إرسال الرسائل SMS غير ممنوحة"))
            return
        }
        OperationLog.updateStatus(app, op.id, "PROCESSING", "جاري إعادة إرسال الكرت يدوياً عبر ${SimRouting.label(op.sim)}...")
        SmsDispatchEngine.executeAsync(app, "alkamel:manual_card_resend") {
            val result = CardSmsSender.resendRecordedCard(
                context = app,
                operationId = op.id,
                phone = op.phone,
                card = op.card,
                amount = op.amount,
                sim = op.sim
            )
            if (!result.success) {
                val err = result.error.ifBlank { "تعذر إعادة إرسال الكرت" }
                OperationLog.updateStatus(app, op.id, "FAILED", "فشل إعادة الإرسال الفوري: $err")
            }
            onFinished(result)
        }
    }

    /**
     * Reprocesses a logged REVIEW/FAILED incoming SMS directly from the UI:
     * - If the operation already had a card allocated, resends that exact card (never draws a second card).
     * - If no card was dispensed yet (e.g., SIM resolution, stock shortage, or parsing failure),
     *   enqueues a verified PendingSale for [targetPhone]/[targetAmount]/[targetSim] and dispatches immediately.
     */
    fun reprocessReviewOperationNow(
        context: Context,
        op: Operation,
        targetPhone: String = op.phone,
        targetAmount: Int = op.amount,
        targetSim: Int = op.sim,
        drainSynchronously: Boolean = false
    ): CardSendResult {
        val app = context.applicationContext
        if (op.card.isNotBlank() && targetPhone.isNotBlank() && targetAmount > 0) {
            var immediateResult = CardSendResult(true)
            if (drainSynchronously) {
                OperationLog.updateStatus(app, op.id, "PROCESSING", "جاري إعادة إرسال الكرت يدوياً عبر ${SimRouting.label(targetSim)}...")
                immediateResult = CardSmsSender.resendRecordedCard(
                    context = app,
                    operationId = op.id,
                    phone = targetPhone,
                    card = op.card,
                    amount = targetAmount,
                    sim = targetSim
                )
                if (!immediateResult.success) {
                    OperationLog.updateStatus(app, op.id, "FAILED", "فشل إعادة الإرسال الفوري: ${immediateResult.error}")
                }
            } else {
                resendLoggedOperationNow(app, op.copy(phone = targetPhone, amount = targetAmount, sim = targetSim))
            }
            return immediateResult
        }

        val cleanPhone = SmsReceiver.normalizeDigitsStatic(targetPhone).filter(Char::isDigit)
        if (cleanPhone.length < 7) {
            return CardSendResult(false, "أدخل رقم جوال صحيح للمشترك (7 أرقام على الأقل)")
        }
        if (targetAmount <= 0) {
            return CardSendResult(false, "أدخل مبلغاً صحيحاً مطابقاً لإحدى فئات الكروت")
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return CardSendResult(false, "صلاحية إرسال الرسائل SMS غير ممنوحة")
        }

        val sim = SimRouting.SIM1
        val simRoute = SimRouting.resolveForSending(app, sim)
        if (!simRoute.isValid) {
            val reason = simRoute.errorMessage ?: "تعذر تحديد ${SimRouting.label(sim)} للإرسال"
            OperationLog.updateStatus(app, op.id, "REVIEW", reason)
            return CardSendResult(false, reason)
        }

        // Guard against double-crediting when reprocessing a REVIEW entry whose amount was already
        // saved into SubscriberCreditManager as accumulated partial credit.
        if (op.error.contains("الرصيد المتراكم")) {
            val savedBalance = SubscriberCreditManager.balance(app, cleanPhone)
            if (savedBalance <= 0) {
                return CardSendResult(
                    false,
                    "تم استهلاك الرصيد المتراكم لهذه الحوالة مسبقاً ضمن عملية صرف كرت مكتملة؛ لا يمكن إعادة إضافتها مرتين"
                )
            }
            val readyCategory = SubscriberCreditManager.findBestDeliverableCategory(app, savedBalance, simRoute.sim)
                ?: return CardSendResult(
                    false,
                    "المبلغ محفوظ بالفعل ضمن رصيد المشترك المتراكم ($savedBalance ريال)، ولا توجد فئة كرت متاحة في مخزون ${SimRouting.label(simRoute.sim)} تطابقه حالياً؛ سيُصرف تلقائياً عند اكتمال فئة متاحة أو عبر تبويب الأرصدة الدائنة"
                )
            val leftover = (savedBalance - readyCategory).coerceAtLeast(0)
            val fingerprint = "reprocess_credit:${op.id}:${System.currentTimeMillis()}"
            val queued = PendingQueue.enqueue(
                context = app,
                fingerprint = fingerprint,
                amount = readyCategory,
                phone = cleanPhone,
                sim = simRoute.sim,
                subscriptionId = simRoute.subscriptionId
            )
            if (!queued) {
                return CardSendResult(false, "تعذر إضافة عملية صرف الرصيد إلى الطابور")
            }
            val created = PendingQueue.pending(app).lastOrNull { it.fingerprint == fingerprint }
                ?: return CardSendResult(false, "تعذر العثور على طلب الصرف في الطابور")
            val settled = SubscriberCreditManager.settleCombinedForReference(
                context = app,
                phone = cleanPhone,
                refId = created.id,
                transferAfterLoan = 0,
                deliveredCardAmount = readyCategory,
                sim = simRoute.sim,
                note = "صرف كرت $readyCategory ريال من الرصيد المتراكم ($savedBalance ريال) عبر إعادة المعالجة"
            )
            if (!settled.applied) {
                PendingQueue.remove(app, created.id)
                return CardSendResult(false, "تعذر خصم الرصيد المتراكم للمشترك؛ لم يتم صرف الكرت")
            }
            PendingQueue.applyCreditSettlement(app, created.id, readyCategory, savedBalance, leftover)
            PendingQueue.allow(app, created.id)
            OperationLog.updateStatus(
                app,
                op.id,
                "PROCESSING",
                "تم صرف الرصيد المتراكم ($readyCategory ريال -> $cleanPhone عبر ${SimRouting.label(simRoute.sim)})"
            )
            if (drainSynchronously) {
                processBlocking(app)
            } else {
                process(app)
            }
            return CardSendResult(true)
        }

        val fingerprint = "reprocess:${op.id}:${System.currentTimeMillis()}"
        val queued = PendingQueue.enqueue(
            context = app,
            fingerprint = fingerprint,
            amount = targetAmount,
            phone = cleanPhone,
            sim = simRoute.sim,
            subscriptionId = simRoute.subscriptionId
        )
        if (!queued) {
            return CardSendResult(false, "تعذر إضافة الحوالة إلى طابور الإرسال")
        }

        val created = PendingQueue.pending(app).lastOrNull { it.fingerprint == fingerprint }
        if (created != null) {
            PendingQueue.allow(app, created.id)
        }
        OperationLog.updateStatus(
            app,
            op.id,
            "PROCESSING",
            "تمت إعادة المعالجة والإدراج في الطابور ($targetAmount ريال -> $cleanPhone عبر ${SimRouting.label(simRoute.sim)})"
        )

        if (drainSynchronously) {
            processBlocking(app)
        } else {
            process(app)
        }
        return CardSendResult(true)
    }
}
