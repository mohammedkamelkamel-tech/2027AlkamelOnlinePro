package ye.alkamel.cardsender

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.UUID

/**
 * Automatic transfer engine for «إدارة المحافظ والتحويلات التلقائية».
 *
 * Strictly enforces all financial safety & concurrency guarantees:
 * 1. Ignores SMS from unregistered senders.
 * 2. Respects each wallet's independent enabled/disabled state.
 * 3. Validates incoming SMS strictly against the wallet's saved message template.
 * 4. Atomically deduplicates every transfer inside SQLite before any SMS dispatch.
 * 5. Never sends a card if subscriber name is not registered in the same wallet.
 * 6. Uses the app's existing CardStore inventory with exact denomination matching only.
 * 7. Reserves a card atomically in-flight (visible to both AutoWallet and legacy CardStore flows)
 *    and NEVER deletes it from CardStore until WalletSmsSentReceiver confirms Activity.RESULT_OK.
 * 8. Releases AutoWalletGate.lock before SmsManager IPC to avoid blocking concurrent threads.
 * 9. Reconciles interrupted/crashed PENDING sends into UNCONFIRMED without deleting the card
 *    and without ever re-sending the transfer or reusing an ambiguous card.
 */
object WalletTransferEngine {

    private const val TAG = "AlKamelAutoWallet"
    private const val STALE_PENDING_TIMEOUT_MS = 2 * 60_000L

    private data class PendingDispatch(
        val walletName: String,
        val subscriberName: String,
        val subscriberPhone: String,
        val cardCategory: Int,
        val cardNumber: String,
        val cardSim: Int,
        val resolvedSubscriptionId: Int,
        val operationUid: String,
        val noticeMessage: String? = null,
        val messageSuffix: String = ""
    )

    /**
     * Evaluates an incoming SMS against registered Auto Wallets.
     *
     * @return true if the sender belongs to a registered Auto Wallet (handled/consumed);
     *         false if no Auto Wallet is registered for this sender (caller may continue other flows).
     */
    fun handleIncomingSms(
        context: Context,
        originating: String,
        displayOriginating: String,
        rawBody: String,
        smsTimestamp: Long,
        sim: Int,
        subscriptionId: Int
    ): Boolean {
        val app = context.applicationContext
        if (rawBody.isBlank()) return false

        // Phase 1: Validate, atomically claim transfer UID, reserve exact card IN_FLIGHT,
        // and persist PENDING operation — then release lock BEFORE SmsManager IPC.
        val dispatch: PendingDispatch = synchronized(AutoWalletGate.lock) {
            AutoWalletDb(app).use { db ->
                // 1. Identify wallet strictly by registered sender address.
                val wallet = db.findWalletBySender(originating, displayOriginating)
                    ?: return false

                // 2. Respect wallet's independent enable/disable toggle.
                if (!wallet.enabled) {
                    Log.i(TAG, "Wallet '${wallet.name}' is disabled; ignoring SMS from $originating")
                    return true
                }

                // 3. Strictly verify incoming message matches this wallet's transfer template.
                val parsed = WalletMessageParser.parseIncoming(wallet.sampleMessage, rawBody)
                if (parsed == null) {
                    val normBody = SmsReceiver.normalizeTextForMatching(rawBody).lowercase(Locale.ROOT)
                    val looksLikeTransfer = (normBody.contains("استلمت") || normBody.contains("تحويل") ||
                        normBody.contains("ايداع") || normBody.contains("حوالة") || normBody.contains("حواله") ||
                        normBody.contains("اضيف") || normBody.contains("مبلغ")) &&
                        (normBody.contains("ريال") || normBody.contains("ر.ي") || normBody.contains("yer") ||
                            Regex("""(?<!\d)7\d{8}(?!\d)""").containsMatchIn(normBody))
                    if (looksLikeTransfer) {
                        // If a Jaib/Jawali sender is also registered in Auto Wallets, allow classic Jaib/Jawali
                        // flow to handle or review standard transfer messages instead of dropping them silently.
                        if (SmsReceiver.isTrustedSenderStatic(originating) || SmsReceiver.isTrustedSenderStatic(displayOriginating)) {
                            Log.w(TAG, "Transfer SMS from '${wallet.senderAddress}' did not match AutoWallet template; falling through to classic Jaib/Jawali handler")
                            return false
                        }
                        val guessedAmount = SmsReceiver().extractTransferAmount(normBody) ?: 0
                        val guessedPhone = Regex("""(?<!\d)(7\d{8})(?!\d)""").find(normBody)?.groupValues?.get(1) ?: "غير محدد"
                        OperationLog.review(
                            app,
                            guessedAmount,
                            guessedPhone,
                            "رسالة حوالة من «${wallet.name}» لم تطابق صيغة المحفظة المحفوظة — راجعها أو أعد المعالجة",
                            rawBody,
                            sim
                        )
                        Log.w(TAG, "Transfer-like SMS from '${wallet.senderAddress}' logged to review due to template mismatch")
                        return true
                    }
                    Log.d(TAG, "SMS from '${wallet.senderAddress}' did not match wallet transfer format; ignored")
                    return true
                }

                // 4. Create deterministic transfer UID & fast-reject duplicates before any work.
                val effectiveTimestamp = if (smsTimestamp > 0L) smsTimestamp else System.currentTimeMillis()
                val transferUid = WalletMessageParser.computeTransferUid(
                    walletId = wallet.id,
                    normalizedSender = wallet.normalizedSender,
                    parsed = parsed,
                    rawBody = rawBody,
                    smsTimestamp = smsTimestamp
                )
                if (db.isTransferProcessed(transferUid)) {
                    Log.w(TAG, "Duplicate wallet transfer ignored (uid=$transferUid, wallet=${wallet.name})")
                    return true
                }

                val operationUid = UUID.randomUUID().toString()
                val cardCategory = parsed.cardCategory ?: 0
                val senderDisplay = originating.ifBlank { displayOriginating }

                // 5. Match extracted payer name against subscribers registered INSIDE THIS SAME WALLET.
                val subscriber = db.findSubscriberByName(wallet.id, parsed.normalizedName)
                if (subscriber == null) {
                    db.claimAndRecordNonSendingOperation(
                        walletId = wallet.id,
                        transferUid = transferUid,
                        op = WalletOperation(
                            id = 0L,
                            operationUid = operationUid,
                            transferUid = transferUid,
                            walletId = wallet.id,
                            walletName = wallet.name,
                            subscriberName = parsed.senderName,
                            subscriberPhone = "",
                            transferAmount = parsed.amount,
                            cardCategory = cardCategory,
                            cardNumber = "",
                            remainingBalance = parsed.remainingBalance.orEmpty(),
                            senderAddress = senderDisplay,
                            rawMessage = rawBody,
                            sim = sim,
                            status = WalletOperationStatus.FAILED,
                            failureReason = "اسم المحوّل «${parsed.senderName}» غير مسجل في مشتركي محفظة «${wallet.name}»",
                            timestamp = effectiveTimestamp
                        )
                    )
                    Log.w(TAG, "Unregistered subscriber '${parsed.senderName}' in wallet '${wallet.name}'; no card sent")
                    return true
                }

                // 6. Validate exact integer card denomination (never send a different denomination).
                if (cardCategory <= 0) {
                    val amountFormatted = String.format(Locale.US, "%.2f", parsed.amount)
                    db.claimAndRecordNonSendingOperation(
                        walletId = wallet.id,
                        transferUid = transferUid,
                        op = WalletOperation(
                            id = 0L,
                            operationUid = operationUid,
                            transferUid = transferUid,
                            walletId = wallet.id,
                            walletName = wallet.name,
                            subscriberName = subscriber.extractedName,
                            subscriberPhone = subscriber.phone,
                            transferAmount = parsed.amount,
                            cardCategory = 0,
                            cardNumber = "",
                            remainingBalance = parsed.remainingBalance.orEmpty(),
                            senderAddress = senderDisplay,
                            rawMessage = rawBody,
                            sim = sim,
                            status = WalletOperationStatus.NO_CARD_FOUND,
                            failureReason = "مبلغ الحوالة ($amountFormatted ريال) لا يطابق فئة كرت صحيحة",
                            timestamp = effectiveTimestamp
                        )
                    )
                    return true
                }

                // 6.2 Isolated Delayed-Transfers guard («الحوالات المتأخرة»):
                // Only intercepts if the operator ALREADY sent a manual card for this subscriber
                // via «الحوالات المتأخرة». Returns false immediately with zero side effects otherwise.
                if (DelayedTransferManager.interceptIfGuarded(
                        context = app,
                        phone = subscriber.phone,
                        amount = cardCategory,
                        sim = sim,
                        subscriptionId = subscriptionId,
                        senderLabel = wallet.name,
                        rawBody = rawBody,
                        fingerprint = "wallet:$transferUid",
                        receivedAtMillis = effectiveTimestamp
                    )
                ) {
                    return true
                }

                // 6.5 Check if this subscriber has an active loan (manual or auto) or saved credit balance.
                val activeLoan = LoanManager.active(app, subscriber.phone)
                val priorCredit = SubscriberCreditManager.balance(app, subscriber.phone)
                val loanRemainingBefore = activeLoan?.effectiveRemaining?.takeIf { it > 0 } ?: 0
                val loanDeductedPlanned = if (activeLoan != null) minOf(cardCategory, loanRemainingBefore) else 0
                val loanRemainingAfterPlanned = (loanRemainingBefore - loanDeductedPlanned).coerceAtLeast(0)
                val transferAfterLoan = (cardCategory - loanDeductedPlanned).coerceAtLeast(0)
                val availablePool = priorCredit + transferAfterLoan
                val inCreditFlow = loanRemainingAfterPlanned == 0 &&
                    transferAfterLoan > 0 &&
                    (activeLoan != null || priorCredit > 0)

                // Branch A: Entire transfer goes toward partial or exact full loan repayment (zero surplus):
                if (activeLoan != null && transferAfterLoan == 0) {
                    if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                        db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = 0,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = sim,
                                status = WalletOperationStatus.FAILED,
                                failureReason = "صلاحية إرسال الرسائل SMS غير ممنوحة؛ لم يتم خصم السلفة أو إرسال الإشعار",
                                timestamp = effectiveTimestamp
                            )
                        )
                        return true
                    }
                    val noticeRoute = SimRouting.resolveForSending(app, sim, subscriptionId)
                    if (!noticeRoute.isValid) {
                        db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = 0,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = sim,
                                status = WalletOperationStatus.FAILED,
                                failureReason = noticeRoute.errorMessage
                                    ?: "تعذر تحديد الشريحة 1 (SIM 1) للإرسال؛ لم يتم خصم السلفة",
                                timestamp = effectiveTimestamp
                            )
                        )
                        OperationLog.review(
                            app,
                            parsed.amount.toInt(),
                            subscriber.phone,
                            noticeRoute.errorMessage ?: "تعذر تحديد الشريحة 1 (SIM 1) للإرسال؛ لم يتم خصم السلفة",
                            rawBody,
                            SimRouting.SIM1
                        )
                        return true
                    }
                    val noteSummary = if (loanRemainingAfterPlanned > 0) {
                        "خصم $loanDeductedPlanned ريال من السلفة • المتبقي: $loanRemainingAfterPlanned ريال"
                    } else {
                        "سداد كامل السلفة (خصم $loanDeductedPlanned ريال)"
                    }
                    val deductionNoticeEnabled = SalafniMessageTemplates.isLoanDeductionNoticeEnabled(
                        app,
                        loanRemainingAfterPlanned
                    )
                    val opNote = if (deductionNoticeEnabled) noteSummary else "$noteSummary • بدون إرسال SMS (الصيغة معطّلة)"
                    val claimed = db.claimAndRecordNonSendingOperation(
                        walletId = wallet.id,
                        transferUid = transferUid,
                        op = WalletOperation(
                            id = 0L,
                            operationUid = operationUid,
                            transferUid = transferUid,
                            walletId = wallet.id,
                            walletName = wallet.name,
                            subscriberName = subscriber.extractedName,
                            subscriberPhone = subscriber.phone,
                            transferAmount = parsed.amount,
                            cardCategory = 0,
                            cardNumber = "",
                            remainingBalance = parsed.remainingBalance.orEmpty(),
                            senderAddress = senderDisplay,
                            rawMessage = rawBody,
                            sim = noticeRoute.sim,
                            status = if (deductionNoticeEnabled) WalletOperationStatus.PENDING else WalletOperationStatus.SUCCESS,
                            failureReason = opNote,
                            timestamp = effectiveTimestamp
                        )
                    )
                    if (!claimed) {
                        Log.w(TAG, "Duplicate wallet loan deduction blocked atomically (uid=$transferUid)")
                        return true
                    }
                    val outcome = LoanManager.applyDeductionForReference(
                        context = app,
                        phone = subscriber.phone,
                        refId = "wallet:$transferUid",
                        purchaseAmount = loanDeductedPlanned
                    )
                    val opLogId = OperationLog.start(app, outcome.deductedAmount, subscriber.phone, "", "wallet:$operationUid", noticeRoute.sim)
                    OperationLog.finish(app, opLogId, true, opNote)
                    if (!deductionNoticeEnabled) {
                        Log.i(TAG, "Skipped disabled Salafni deduction notice SMS for wallet transfer uid=$transferUid")
                        null
                    } else {
                        PendingDispatch(
                            walletName = wallet.name,
                            subscriberName = subscriber.extractedName,
                            subscriberPhone = subscriber.phone,
                            cardCategory = 0,
                            cardNumber = "",
                            cardSim = noticeRoute.sim,
                            resolvedSubscriptionId = noticeRoute.subscriptionId,
                            operationUid = operationUid,
                            noticeMessage = LoanManager.buildDeductionNoticeSms(
                                context = app,
                                deductedAmount = outcome.deductedAmount,
                                remainingAmount = outcome.remainingAmount,
                                phone = subscriber.phone
                            )
                        )
                    }
                } else {
                    // Resolve target delivery category & candidate cards using the combined pool
                    // (priorCredit + transferAfterLoan) so both loan surpluses AND partial transfers
                    // seamlessly accumulate and auto-dispense via SIM 1 once an available denomination is covered.
                    val resolvedSelection = findBestWalletCandidatesForPool(
                        context = app,
                        db = db,
                        availableAmount = availablePool,
                        preferredSim = SimRouting.SIM1,
                        allowLowerCategory = priorCredit > 0
                    )
                    val effectiveCreditFlow = loanRemainingAfterPlanned == 0 &&
                        transferAfterLoan > 0 &&
                        (inCreditFlow || resolvedSelection == null || resolvedSelection.first < availablePool)

                    // Branch B: No available in-stock card category is covered by availablePool yet.
                    // - If an active loan was settled with surplus -> record SUCCESS, settle loan, save surplus silently.
                    // - If NO active loan (regular non-loan partial transfer) -> record NO_CARD_FOUND with the exact
                    //   accumulated balance & reason, save transferAfterLoan into SubscriberCreditManager, and record
                    //   clearly in OperationLog.review so the operator sees why no card was dispensed yet.
                    if (effectiveCreditFlow && resolvedSelection == null) {
                        val isLoanSurplus = activeLoan != null && loanDeductedPlanned > 0
                        val noteSummary = when {
                            isLoanSurplus ->
                                "سداد السلفة ($loanDeductedPlanned ريال) وحفظ فائض $transferAfterLoan ريال كرصيد دائن (الرصيد الدائن: $availablePool ريال) • بدون إرسال SMS"
                            priorCredit > 0 ->
                                "تم تجميع مبلغ جزئي $transferAfterLoan ريال مع الرصيد السابق ($priorCredit ريال) — الرصيد المتراكم للمشترك: $availablePool ريال • المبلغ لا يستوفي فئة كرت متوفرة في المخزون بعد؛ سيتم التجميع والصرف تلقائياً عبر الشريحة 1 عند اكتمال فئة متوفرة"
                            else ->
                                "تم حفظ مبلغ جزئي $transferAfterLoan ريال كرصيد معلّق للمشترك — الرصيد المتراكم: $availablePool ريال • المبلغ لا يستوفي فئة كرت متوفرة في المخزون بعد؛ سيتم التجميع والصرف تلقائياً عبر الشريحة 1 عند اكتمال فئة متوفرة"
                        }
                        val claimed = db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = if (isLoanSurplus) 0 else availablePool,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = SimRouting.SIM1,
                                status = if (isLoanSurplus) WalletOperationStatus.SUCCESS else WalletOperationStatus.NO_CARD_FOUND,
                                failureReason = noteSummary,
                                timestamp = effectiveTimestamp
                            )
                        )
                        if (!claimed) {
                            Log.w(TAG, "Duplicate wallet partial/surplus credit blocked atomically (uid=$transferUid)")
                            return true
                        }
                        if (isLoanSurplus) {
                            LoanManager.applyDeductionForReference(
                                context = app,
                                phone = subscriber.phone,
                                refId = "wallet:$transferUid",
                                purchaseAmount = loanDeductedPlanned
                            )
                        }
                        val creditOutcome = SubscriberCreditManager.addCreditForReference(
                            context = app,
                            phone = subscriber.phone,
                            refId = "wallet:$transferUid",
                            surplusAmount = transferAfterLoan,
                            sim = SimRouting.SIM1,
                            note = noteSummary
                        )
                        if (isLoanSurplus) {
                            val opLogId = OperationLog.start(app, cardCategory, subscriber.phone, "", "wallet:$operationUid", SimRouting.SIM1)
                            OperationLog.finish(app, opLogId, true, noteSummary)
                        } else {
                            OperationLog.review(app, cardCategory, subscriber.phone, noteSummary, rawBody, SimRouting.SIM1)
                        }
                        Log.i(
                            TAG,
                            "Wallet partial/surplus saved as credit: phone=${subscriber.phone} added=$transferAfterLoan newBalance=${creditOutcome.newBalance} loanSurplus=$isLoanSurplus"
                        )
                        return true
                    }

                    val deliveryCategory = resolvedSelection?.first ?: transferAfterLoan
                    val candidates = resolvedSelection?.second.orEmpty()
                    if (candidates.isEmpty()) {
                        db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = deliveryCategory,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = sim,
                                status = WalletOperationStatus.NO_CARD_FOUND,
                                failureReason = "لا يوجد كرت متوفر في المخزون لفئة $deliveryCategory ريال",
                                timestamp = effectiveTimestamp
                            )
                        )
                        Log.w(TAG, "No stock for category $deliveryCategory in CardStore for '${subscriber.extractedName}'")
                        return true
                    }

                    // 8. Verify SEND_SMS permission before reserving any card.
                    if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                        db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = deliveryCategory,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = candidates.first().second,
                                status = WalletOperationStatus.FAILED,
                                failureReason = "صلاحية إرسال الرسائل SMS غير ممنوحة؛ بقي الكرت في المخزون",
                                timestamp = effectiveTimestamp
                            )
                        )
                        return true
                    }

                    // 9. Validate SIM route BEFORE reserving any card or mutating loan/credit balances,
                    //    then atomically claim transfer UID + reserve card IN_FLIGHT + insert PENDING operation.
                    val routeCache = mutableMapOf<Int, SimResolutionResult>()
                    val routableCandidates = candidates.mapNotNull { (cardNumber, cardSim) ->
                        val resolved = routeCache.getOrPut(cardSim) {
                            SimRouting.resolveForSending(app, cardSim, subscriptionId)
                        }
                        if (resolved.isValid) Triple(cardNumber, resolved.sim, resolved.subscriptionId) else null
                    }
                    if (routableCandidates.isEmpty()) {
                        val routeError = routeCache.values.firstOrNull { !it.errorMessage.isNullOrBlank() }?.errorMessage
                            ?: "تعذر تحديد الشريحة 1 (SIM 1) للإرسال؛ بقي الكرت في المخزون ولم يتم تعديل الرصيد"
                        db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = deliveryCategory,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = SimRouting.SIM1,
                                status = WalletOperationStatus.FAILED,
                                failureReason = routeError,
                                timestamp = effectiveTimestamp
                            )
                        )
                        OperationLog.review(app, deliveryCategory, subscriber.phone, routeError, rawBody, SimRouting.SIM1)
                        return true
                    }

                    if (activeLoan != null && loanDeductedPlanned > 0 &&
                        !SalafniMessageTemplates.isEnabled(app, SalafniMessageTemplateKey.CARD_WITH_LOAN_DEDUCTION)
                    ) {
                        val disabledReason = "تم خصم السلفة $loanDeductedPlanned ريال، لكن صيغة «إرسال الكرت وخصم السلفة بنفس الوقت» معطّلة — لم تُرسل رسالة الكرت ($deliveryCategory ريال) تلقائياً"
                        val claimed = db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = deliveryCategory,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = routableCandidates.first().second,
                                status = WalletOperationStatus.FAILED,
                                failureReason = disabledReason,
                                timestamp = effectiveTimestamp
                            )
                        )
                        if (claimed) {
                            val outcome = LoanManager.applyDeductionForReference(
                                context = app,
                                phone = subscriber.phone,
                                refId = "wallet:$transferUid",
                                purchaseAmount = loanDeductedPlanned
                            )
                            val opLogId = OperationLog.start(app, outcome.deductedAmount, subscriber.phone, "", "wallet:$operationUid", routableCandidates.first().second)
                            OperationLog.finish(app, opLogId, true, disabledReason)
                        }
                        return true
                    }

                    val leftoverCredit = if (effectiveCreditFlow) (availablePool - deliveryCategory).coerceAtLeast(0) else 0
                    var claimedDispatch: PendingDispatch? = null
                    for ((cardNumber, cardSim, resolvedSubId) in routableCandidates) {
                        val claim = db.claimAndPreparePendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = deliveryCategory,
                                cardNumber = cardNumber,
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = cardSim,
                                status = WalletOperationStatus.PENDING,
                                failureReason = "",
                                timestamp = effectiveTimestamp
                            )
                        )
                        when (claim) {
                            WalletClaimResult.Claimed -> {
                                var combinedLoanCardMsg: String? = null
                                val suffix = if (activeLoan != null && loanDeductedPlanned > 0) {
                                    val outcome = LoanManager.applyDeductionForReference(
                                        context = app,
                                        phone = subscriber.phone,
                                        refId = "wallet:$transferUid",
                                        purchaseAmount = loanDeductedPlanned
                                    )
                                    val logNote = buildString {
                                        append("خصم ${outcome.deductedAmount} ريال وسداد كامل السلفة + إرسال كرت $deliveryCategory ريال")
                                        if (leftoverCredit > 0) append(" • فائض محفوظ: $leftoverCredit ريال")
                                    }
                                    val opLogId = OperationLog.start(app, outcome.deductedAmount, subscriber.phone, cardNumber, "wallet:$operationUid", cardSim)
                                    OperationLog.finish(app, opLogId, true, logNote)
                                    combinedLoanCardMsg = LoanManager.buildCardWithLoanDeductionSms(
                                        context = app,
                                        cardAmount = deliveryCategory,
                                        cardNumber = cardNumber,
                                        deductedLoanAmount = outcome.deductedAmount,
                                        phone = subscriber.phone,
                                        remainingCredit = leftoverCredit
                                    )
                                    ""
                                } else {
                                    SubscriberCreditManager.buildCreditCardSuffix(
                                        context = app,
                                        remainingCredit = leftoverCredit,
                                        phone = subscriber.phone,
                                        cardAmount = deliveryCategory
                                    )
                                }

                                if (effectiveCreditFlow && (priorCredit > 0 || leftoverCredit > 0)) {
                                    val creditNote = buildString {
                                        if (priorCredit > 0) {
                                            append("تجميع رصيد دائن ($priorCredit ريال) + تحويل ($transferAfterLoan ريال) -> صرف كرت $deliveryCategory ريال")
                                        } else {
                                            append("صرف كرت $deliveryCategory ريال")
                                        }
                                        if (leftoverCredit > 0) {
                                            append(" • فائض محفوظ: $leftoverCredit ريال")
                                        } else if (priorCredit > 0) {
                                            append(" • الرصيد الدائن: 0 ريال")
                                        }
                                    }
                                    SubscriberCreditManager.settleCombinedForReference(
                                        context = app,
                                        phone = subscriber.phone,
                                        refId = "wallet:$transferUid",
                                        transferAfterLoan = transferAfterLoan,
                                        deliveredCardAmount = deliveryCategory,
                                        sim = cardSim,
                                        note = creditNote
                                    )
                                    if (activeLoan == null) {
                                        val opLogId = OperationLog.start(app, deliveryCategory, subscriber.phone, cardNumber, "wallet:$operationUid", cardSim)
                                        OperationLog.finish(app, opLogId, true, creditNote)
                                    }
                                }

                                claimedDispatch = PendingDispatch(
                                    walletName = wallet.name,
                                    subscriberName = subscriber.extractedName,
                                    subscriberPhone = subscriber.phone,
                                    cardCategory = deliveryCategory,
                                    cardNumber = cardNumber,
                                    cardSim = cardSim,
                                    resolvedSubscriptionId = resolvedSubId,
                                    operationUid = operationUid,
                                    noticeMessage = combinedLoanCardMsg,
                                    messageSuffix = suffix
                                )
                                break
                            }
                            WalletClaimResult.DuplicateTransfer -> {
                                Log.w(TAG, "Duplicate wallet transfer blocked atomically (uid=$transferUid)")
                                return true
                            }
                            WalletClaimResult.CardAlreadyReserved -> {
                                continue
                            }
                        }
                    }

                    if (claimedDispatch == null) {
                        db.claimAndRecordNonSendingOperation(
                            walletId = wallet.id,
                            transferUid = transferUid,
                            op = WalletOperation(
                                id = 0L,
                                operationUid = operationUid,
                                transferUid = transferUid,
                                walletId = wallet.id,
                                walletName = wallet.name,
                                subscriberName = subscriber.extractedName,
                                subscriberPhone = subscriber.phone,
                                transferAmount = parsed.amount,
                                cardCategory = deliveryCategory,
                                cardNumber = "",
                                remainingBalance = parsed.remainingBalance.orEmpty(),
                                senderAddress = senderDisplay,
                                rawMessage = rawBody,
                                sim = sim,
                                status = WalletOperationStatus.NO_CARD_FOUND,
                                failureReason = "جميع كروت فئة $deliveryCategory ريال محجوزة حالياً لعمليات أخرى قيد الإرسال",
                                timestamp = effectiveTimestamp
                            )
                        )
                        return true
                    }

                    claimedDispatch
                }
            }
        } ?: return true

        // Phase 2: Dispatch card SMS OUTSIDE AutoWalletGate.lock so SmsManager IPC never blocks other receivers.
        val sendResult = try {
            if (!dispatch.noticeMessage.isNullOrBlank()) {
                WalletSmsSender.sendNotice(
                    context = app,
                    phone = dispatch.subscriberPhone,
                    message = dispatch.noticeMessage,
                    subscriptionId = dispatch.resolvedSubscriptionId,
                    operationUid = dispatch.operationUid,
                    sim = dispatch.cardSim,
                    attempt = 0
                )
            } else {
                WalletSmsSender.sendCard(
                    context = app,
                    phone = dispatch.subscriberPhone,
                    card = dispatch.cardNumber,
                    amount = dispatch.cardCategory,
                    sim = dispatch.cardSim,
                    subscriptionId = dispatch.resolvedSubscriptionId,
                    operationUid = dispatch.operationUid,
                    messageSuffix = dispatch.messageSuffix,
                    attempt = 0
                )
            }
        } catch (e: Exception) {
            CardSendResult(false, e.localizedMessage ?: "تعذر إرسال رسالة الكرت؛ بقي الكرت في المخزون")
        }

        // Phase 3: If SmsManager submission itself threw immediately (no SMS queued),
        // mark FAILED and release the IN_FLIGHT card lock so the untouched card in CardStore stays available.
        if (!sendResult.success) {
            val failMsg = sendResult.error.ifBlank { "تعذر إرسال رسالة الكرت عبر الشريحة 1 (SIM 1)؛ بقي الكرت في المخزون" }
            synchronized(AutoWalletGate.lock) {
                AutoWalletDb(app).use { db ->
                    db.finalizeOperationFailure(
                        operationUid = dispatch.operationUid,
                        failureReason = failMsg,
                        releaseCardLock = true
                    )
                }
            }
            OperationLog.review(app, dispatch.cardCategory, dispatch.subscriberPhone, failMsg, "", SimRouting.SIM1)
            Log.e(TAG, "Immediate SMS submit failure for ${dispatch.operationUid}: $failMsg")
        } else {
            Log.i(
                TAG,
                "Wallet card SMS submitted (awaiting send confirmation): wallet=${dispatch.walletName} sub=${dispatch.subscriberName} phone=${dispatch.subscriberPhone} cat=${dispatch.cardCategory}"
            )
        }

        return true
    }

    /**
     * Executes a scheduled automatic retry for a PENDING wallet operation whose earlier SMS attempt
     * failed transiently on the carrier/modem, reusing the exact reserved card without ever issuing a second card.
     */
    internal fun retryPendingOperation(context: Context, operationUid: String, attempt: Int) {
        val app = context.applicationContext
        val op = synchronized(AutoWalletGate.lock) {
            AutoWalletDb(app).use { db ->
                db.getOperationByUid(operationUid)?.takeIf {
                    it.status == WalletOperationStatus.PENDING &&
                        it.subscriberPhone.isNotBlank() &&
                        it.cardNumber.isNotBlank() &&
                        it.cardCategory > 0
                }
            }
        } ?: return

        val route = SimRouting.resolveForSending(app, SimRouting.SIM1, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (!route.isValid) {
            val err = route.errorMessage ?: "تعذر تحديد ${SimRouting.label(SimRouting.SIM1)} أثناء إعادة المحاولة التلقائية"
            synchronized(AutoWalletGate.lock) {
                AutoWalletDb(app).use { db ->
                    db.finalizeOperationFailure(operationUid, err, releaseCardLock = false)
                }
            }
            OperationLog.review(app, op.cardCategory, op.subscriberPhone, err, "", SimRouting.SIM1)
            return
        }

        val sendResult = try {
            WalletSmsSender.sendCard(
                context = app,
                phone = op.subscriberPhone,
                card = op.cardNumber,
                amount = op.cardCategory,
                sim = route.sim,
                subscriptionId = route.subscriptionId,
                operationUid = op.operationUid,
                attempt = attempt
            )
        } catch (e: Exception) {
            CardSendResult(false, e.localizedMessage ?: "تعذر إعادة إرسال رسالة الكرت")
        }

        if (!sendResult.success) {
            if (SmsDispatchEngine.autoRetryEnabled && attempt < SmsDispatchEngine.MAX_AUTO_RETRIES) {
                val nextAttempt = attempt + 1
                synchronized(AutoWalletGate.lock) {
                    AutoWalletDb(app).use { db ->
                        db.updatePendingRetryNote(
                            operationUid,
                            "${sendResult.error} — جاري إعادة الإرسال تلقائياً ($nextAttempt/${SmsDispatchEngine.MAX_AUTO_RETRIES})"
                        )
                    }
                }
                SmsDispatchEngine.scheduleRetry(app, "alkamel:wallet_auto_retry", nextAttempt) {
                    retryPendingOperation(app, operationUid, nextAttempt)
                }
            } else {
                synchronized(AutoWalletGate.lock) {
                    AutoWalletDb(app).use { db ->
                        db.finalizeOperationFailure(
                            operationUid = operationUid,
                            failureReason = "فشل إرسال SMS بعد ${attempt + 1} محاولات: ${sendResult.error} — يمكنك إعادة الإرسال الفوري",
                            releaseCardLock = false
                        )
                    }
                }
            }
        }
    }

    /**
     * Immediately resends a FAILED, UNCONFIRMED, or NO_CARD_FOUND wallet operation from the UI.
     * - If the operation already had a card allocated, resends that EXACT card (never draws a second card).
     * - If no card was allocated yet (e.g., NO_CARD_FOUND or earlier route/permission failure), allocates
     *   a matching card from CardStore and dispatches immediately via [SmsDispatchEngine].
     */
    fun resendOperation(context: Context, operationUid: String): CardSendResult {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return CardSendResult(false, "صلاحية إرسال الرسائل SMS غير ممنوحة")
        }
        CardStore.initializeFiles(app)

        var targetPhone = ""
        var targetCard = ""
        var targetCategory = 0
        var targetSim = SimRouting.SIM1
        var targetSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        var freshlyAllocated = false

        val prepError: String? = synchronized(AutoWalletGate.lock) {
            AutoWalletDb(app).use { db ->
                val op = db.getOperationByUid(operationUid)
                    ?: return@synchronized "تعذر العثور على سجل العملية لإعادة الإرسال"
                if (op.status == WalletOperationStatus.SUCCESS) {
                    return@synchronized "تم تأكيد إرسال هذه العملية مسبقاً"
                }
                if (op.status == WalletOperationStatus.PENDING) {
                    return@synchronized "العملية قيد الإرسال حالياً"
                }
                if (op.subscriberPhone.isBlank()) {
                    return@synchronized "لا يوجد رقم جوال مسجل للمشترك في هذه العملية"
                }
                if (op.cardCategory <= 0 && op.cardNumber.isBlank()) {
                    return@synchronized "لا توجد فئة كرت صالحة لإعادة الإرسال"
                }

                val existingCard = op.cardNumber.trim()
                val isSavedPartialCreditOp = op.status == WalletOperationStatus.NO_CARD_FOUND &&
                    existingCard.isBlank() &&
                    op.failureReason.contains("الرصيد المتراكم")
                if (isSavedPartialCreditOp) {
                    val savedCredit = SubscriberCreditManager.balance(app, op.subscriberPhone)
                    if (savedCredit < op.cardCategory) {
                        return@synchronized "تم استهلاك الرصيد المتراكم لهذه الحوالة مسبقاً ضمن عملية صرف كرت مكتملة؛ لا يمكن إعادة صرفها مرتين"
                    }
                }
                val resolvedCardAndSim: Pair<String, Int>? = if (existingCard.isNotBlank()) {
                    existingCard to SimRouting.normalizeSim(op.sim)
                } else {
                    freshlyAllocated = true
                    listAvailableCandidateCards(app, db, op.cardCategory, op.sim).firstOrNull()
                }
                if (resolvedCardAndSim == null) {
                    return@synchronized "لا يوجد كرت متوفر حالياً في المخزون لفئة ${op.cardCategory} ريال"
                }

                val route = SimRouting.resolveForSending(app, resolvedCardAndSim.second, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                if (!route.isValid) {
                    return@synchronized (route.errorMessage ?: "تعذر تحديد الشريحة الصحيحة لإعادة الإرسال")
                }

                val prepared = db.prepareOperationForManualResend(
                    operationUid = op.operationUid,
                    assignedCard = resolvedCardAndSim.first,
                    resolvedSim = route.sim
                )
                if (!prepared) {
                    return@synchronized "تعذر تجهيز الكرت لإعادة الإرسال (قد يكون محجوزاً أو مستهلكاً بالفعل)"
                }

                if (isSavedPartialCreditOp) {
                    SubscriberCreditManager.settleCombinedForReference(
                        context = app,
                        phone = op.subscriberPhone,
                        refId = "wallet_resend:${op.operationUid}",
                        transferAfterLoan = 0,
                        deliveredCardAmount = op.cardCategory,
                        sim = route.sim,
                        note = "صرف كرت ${op.cardCategory} ريال من الرصيد المتراكم عبر إعادة الإرسال الفوري"
                    )
                }

                targetPhone = op.subscriberPhone
                targetCard = resolvedCardAndSim.first
                targetCategory = op.cardCategory
                targetSim = route.sim
                targetSubId = route.subscriptionId
                null
            }
        }
        if (prepError != null) {
            return CardSendResult(false, prepError)
        }

        val sendResult = try {
            WalletSmsSender.sendCard(
                context = app,
                phone = targetPhone,
                card = targetCard,
                amount = targetCategory,
                sim = targetSim,
                subscriptionId = targetSubId,
                operationUid = operationUid,
                attempt = 0
            )
        } catch (e: Exception) {
            CardSendResult(false, e.localizedMessage ?: "تعذر إرسال رسالة الكرت")
        }

        if (!sendResult.success) {
            synchronized(AutoWalletGate.lock) {
                AutoWalletDb(app).use { db ->
                    db.finalizeOperationFailure(
                        operationUid = operationUid,
                        failureReason = "فشل إعادة الإرسال الفوري: ${sendResult.error}",
                        releaseCardLock = freshlyAllocated
                    )
                }
            }
            return sendResult
        }

        return CardSendResult(true)
    }

    /**
     * Reconciles any PENDING wallet operations whose SMS sent confirmation never arrived
     * (e.g., process killed or device rebooted mid-send).
     *
     * @param forceAll true on device boot (all prior PENDING broadcasts are permanently lost);
     *                 false on normal app startup/resume (only marks sends older than 2 minutes).
     */
    fun reconcileInterruptedOperations(context: Context, forceAll: Boolean = false): Int {
        val app = context.applicationContext
        val staleBefore = if (forceAll) Long.MAX_VALUE else System.currentTimeMillis() - STALE_PENDING_TIMEOUT_MS
        return AutoWalletDb(app).use { db ->
            db.reconcileInterruptedOperations(staleBefore)
        }
    }

    /**
     * Resolves the highest configured in-stock card category and available candidate cards that
     * [availableAmount] equals or covers (`category <= availableAmount`).
     * - Prefers an exact match first (`category == availableAmount`, leftover = 0).
     * - Otherwise selects the largest in-stock category `<= availableAmount` that has unlocked
     *   available cards so the card is dispensed automatically via SIM 1 and any remaining surplus
     *   (`availableAmount - category`) is saved as subscriber credit.
     */
    private fun findBestWalletCandidatesForPool(
        context: Context,
        db: AutoWalletDb,
        availableAmount: Int,
        preferredSim: Int,
        allowLowerCategory: Boolean = false
    ): Pair<Int, List<Pair<String, Int>>>? {
        if (availableAmount <= 0) return null
        val exact = listAvailableCandidateCards(context, db, availableAmount, preferredSim)
        if (exact.isNotEmpty()) return availableAmount to exact
        if (!allowLowerCategory) return null
        val candidateCategories = CardStore.categories(context)
            .filter { it in 1 until availableAmount }
            .sortedDescending()
        for (category in candidateCategories) {
            val cards = listAvailableCandidateCards(context, db, category, preferredSim)
            if (cards.isNotEmpty()) {
                return category to cards
            }
        }
        return null
    }

    /**
     * Returns all candidate available cards of the EXACT requested category from CardStore
     * without removing any card from disk. Excludes sold cards, globally allocated cards,
     * and all reserved/consumed/ambiguous cards in AutoWallet.
     */
    private fun listAvailableCandidateCards(
        context: Context,
        db: AutoWalletDb,
        category: Int,
        preferredSim: Int
    ): List<Pair<String, Int>> {
        val lockedInDb = db.getAllLockedCardNumbers()
        val lockedMirror = AutoWalletCardLock.allLockedCards(context)
        val candidateSim = SimRouting.DEFAULT_SIM

        val candidates = mutableListOf<Pair<String, Int>>()
        val seen = mutableSetOf<String>()
        if (CardStore.categories(context).contains(category)) {
            CardStore.cards(context, category).forEach { rawCard ->
                val card = rawCard.trim()
                if (card.isNotEmpty() &&
                    card !in seen &&
                    card !in lockedInDb &&
                    card !in lockedMirror &&
                    !CardStore.isCardAllocatedOrSold(context, card)
                ) {
                    seen.add(card)
                    candidates.add(card to candidateSim)
                }
            }
        }
        return candidates
    }

    fun resolveDefaultSubscriptionId(intentSubscriptionId: Int?): Int {
        return intentSubscriptionId ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }
}
