package ye.alkamel.cardsender

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.util.Log
import androidx.core.content.ContextCompat
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.regex.Pattern

class SmsReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AlKamelCardSender"

        /** Dedicated fast daemon executor strictly for incoming SMS parsing + queue persistence. */
        private val ingestExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "alkamel-sms-ingest").apply { isDaemon = true }
        }

        private val phonePattern = Pattern.compile("""(?<!\d)(7\d{8})(?!\d)""")

        internal fun normalizeTextForMatching(rawBody: String): String =
            normalizeSmsTextStatic(normalizeDigitsStatic(rawBody))

        internal fun normalizeDigitsStatic(value: String): String = buildString(value.length) {
            value.forEach { ch ->
                append(
                    when (ch) {
                        in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                        in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                        else -> ch
                    }
                )
            }
        }

        internal fun normalizeSmsTextStatic(value: String): String {
            return value
                // Arabic hamza/alif variants should not change keyword matching.
                .replace(Regex("[أإآٱ]"), "ا")
                // Providers sometimes insert a hyphen before the beneficiary number.
                .replace(Regex("[-‐‑‒–—−]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        internal fun normalizeSenderStatic(sender: String): String =
            sender.trim().lowercase().replace(" ", "").replace("-", "")

        internal fun isTrustedSenderStatic(sender: String): Boolean {
            val norm = normalizeSenderStatic(sender)
            return norm == "jaib" || norm == "jawali"
        }

        /**
         * Unified incoming SMS ingestion entrypoint used by both live [SmsReceiver] broadcasts
         * and [IncomingSmsReconciler] read-only inbox recovery.
         *
         * @return true if the message was handled, queued, or explicitly recorded in review/error log.
         */
        internal fun ingestIncomingSms(
            context: Context,
            originating: String,
            displayOriginating: String,
            rawBody: String,
            smsTimestamp: Long,
            resolvedSim: Int?,
            resolvedSubId: Int?,
            drainSynchronously: Boolean,
            sourceLabel: String = ""
        ): Boolean {
            return SmsReceiver().processSingleMessage(
                context = context,
                originating = originating,
                displayOriginating = displayOriginating,
                rawBody = rawBody,
                smsTimestamp = smsTimestamp,
                resolvedSim = resolvedSim,
                resolvedSubId = resolvedSubId,
                drainSynchronously = drainSynchronously,
                sourceLabel = sourceLabel
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.provider.Telephony.SMS_RECEIVED") return
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            // Direct invocation (e.g. unit/Robolectric tests): run synchronously for deterministic assertions.
            try {
                CardStore.initializeFiles(app)
                process(app, intent, drainSynchronously = true)
            } catch (e: Exception) {
                Log.e(TAG, "SMS processing error", e)
            }
            return
        }
        // Real Android broadcast: persist & enqueue rapidly on ingestExecutor without blocking on
        // SmsManager pacing/retries, then finish goAsync() well before Android's 10s broadcast timeout.
        ingestExecutor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:sms_receiver", 20_000L)
            try {
                CardStore.initializeFiles(app)
                process(app, intent, drainSynchronously = false)
                // Schedule a short read-only inbox check (with 5-minute burst lookback) to recover
                // any sibling SMS dropped by the OS during a same-minute burst on SIM 1.
                IncomingSmsReconciler.schedulePostBroadcastCheck(app)
            } catch (e: Exception) {
                Log.e(TAG, "SMS processing error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    private fun process(context: Context, intent: Intent, drainSynchronously: Boolean) {
        val bundle: Bundle = intent.extras ?: return
        val pdus = bundle.get("pdus") as? Array<*> ?: return
        val format = bundle.getString("format")
        val messages = pdus.mapNotNull {
            try {
                SmsMessage.createFromPdu(it as ByteArray, format)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode SMS PDU", e)
                null
            }
        }
        if (messages.isEmpty()) return

        val rawSubId = SimRouting.subscriptionIdFromIntent(intent)
        val explicitSlotSim = SimRouting.explicitSlotSimFromIntent(intent)
        if (rawSubId != null && explicitSlotSim != null) {
            SimRouting.rememberIncomingIntentBinding(context, explicitSlotSim, rawSubId)
        }
        // Keep the foreground service alive when woken by an incoming SMS while UI is closed.
        if (AlKamelBackgroundService.shouldRun(context)) {
            AlKamelBackgroundService.startIfEnabled(context)
        }
        val resolvedSim = SimRouting.simFromIntent(context, intent)
            ?: rawSubId?.let { SimRouting.simFromSubscriptionId(context, it) }
        val resolvedSubId = rawSubId ?: resolvedSim?.let { sim ->
            SimRouting.resolveSubscriptionForSim(context, sim)
                .takeIf { it.isValid && it.subscriptionId != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID }
                ?.subscriptionId
        }

        // Group multipart PDUs strictly by originating sender so distinct senders bundled in one
        // broadcast are never concatenated into a single body.
        val groupedBySender = LinkedHashMap<String, MutableList<SmsMessage>>()
        for (msg in messages) {
            val key = (msg.originatingAddress?.trim().orEmpty())
                .ifBlank { msg.displayOriginatingAddress?.trim().orEmpty() }
            groupedBySender.getOrPut(key) { mutableListOf() }.add(msg)
        }

        for ((_, partList) in groupedBySender) {
            val originating = partList.firstOrNull()?.originatingAddress?.trim().orEmpty()
            val displayOriginating = partList.firstOrNull()?.displayOriginatingAddress?.trim().orEmpty()
            val rawBody = partList.joinToString("") { it.messageBody ?: "" }.trim()
            if (rawBody.isBlank()) continue
            val smsTimestamp = partList.firstOrNull()?.timestampMillis ?: 0L

            if (isTrustedSender(originating) || isTrustedSender(displayOriginating)) {
                IncomingSmsReconciler.recordBroadcastReceipt(
                    context = context,
                    originating = originating,
                    displayOriginating = displayOriginating,
                    rawBody = rawBody,
                    smsTimestamp = smsTimestamp
                )
            }

            processSingleMessage(
                context = context,
                originating = originating,
                displayOriginating = displayOriginating,
                rawBody = rawBody,
                smsTimestamp = smsTimestamp,
                resolvedSim = resolvedSim,
                resolvedSubId = resolvedSubId,
                drainSynchronously = drainSynchronously
            )
        }
    }

    private fun processSingleMessage(
        context: Context,
        originating: String,
        displayOriginating: String,
        rawBody: String,
        smsTimestamp: Long,
        resolvedSim: Int?,
        resolvedSubId: Int?,
        drainSynchronously: Boolean,
        sourceLabel: String = ""
    ): Boolean {
        if (rawBody.isBlank()) return false
        val body = normalizeSmsText(normalizeDigits(rawBody))
        val fallbackSim = resolvedSim ?: SimRouting.SIM1
        val prefixNote = if (sourceLabel.isNotBlank()) "[$sourceLabel] " else ""

        try {
            // Customer-initiated loan request. This branch is deliberately handled before
            // wallet sender validation because the SMS originates from the subscriber.
            if (body.equals("سلفني", ignoreCase = true) || body.equals("سلفني ", ignoreCase = true)) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return false
                val sim = resolvedSim ?: return false
                val subscriptionId = resolvedSubId ?: return false
                handleLoanRequest(context, originating, subscriptionId, sim)
                return true
            }

            // Quiz & Prizes («المسابقة والجوائز»): strictly intercepts subscriber SMS starting
            // with «ج» + digits while an active question is open; ignores all other messages.
            val contestResult = ContestManager.handleIncomingSms(
                context = context,
                senderRaw = originating,
                rawBody = rawBody,
                sim = fallbackSim,
                subscriptionId = resolvedSubId ?: android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID
            )
            if (contestResult.handled) {
                return true
            }

            // Independent Auto Wallets & Automatic Transfers module.
            // Only intercepts SMS whose sender is explicitly registered in AutoWalletDb;
            // returns false for all other senders (or non-matching Jaib/Jawali transfers) so classic flow handles them.
            if (WalletTransferEngine.handleIncomingSms(
                    context = context,
                    originating = originating,
                    displayOriginating = displayOriginating,
                    rawBody = rawBody,
                    smsTimestamp = smsTimestamp,
                    sim = fallbackSim,
                    subscriptionId = WalletTransferEngine.resolveDefaultSubscriptionId(resolvedSubId)
                )
            ) {
                IncomingSmsReconciler.recordBroadcastReceipt(
                    context = context,
                    originating = originating,
                    displayOriginating = displayOriginating,
                    rawBody = rawBody,
                    smsTimestamp = smsTimestamp
                )
                return true
            }

            val senderHint = when {
                isTrustedSender(originating) -> normalizeSender(originating)
                isTrustedSender(displayOriginating) -> normalizeSender(displayOriginating)
                else -> return false
            }

            val isJawali = senderHint == "jawali"
            val isJaib = senderHint == "jaib"
            if (!isJawali && !isJaib) {
                Log.d(TAG, "Ignoring non-Jaib/Jawali sender: $senderHint")
                return false
            }

            val lower = body.lowercase()
            val transactionLike = lower.contains("تحويل") || lower.contains("استلمت") ||
                lower.contains("اضيف") || lower.contains("أضيف") || lower.contains("اضافة") ||
                lower.contains("اضافه") || lower.contains("ايداع") || lower.contains("حوالة") ||
                lower.contains("حواله") || lower.contains("yer") || lower.contains("ريال") ||
                lower.contains("ر.ي") || lower.contains("مبلغ") || lower.contains("وصل") ||
                lower.contains("رصيد") || lower.contains("حسابك")

            // Quick extraction helpers so even early failures (missing permission or unresolved SIM)
            // record full phone/amount details in OperationLog.review for 1-tap recovery.
            val parsedPhones = extractPhones(body)
            val quickAmount = extractTransferAmount(body) ?: 0
            val quickPhone = if (isJaib) {
                parsedPhones.lastOrNull { it.length >= 9 } ?: findAlternateDestination(context, body, fallbackSim)
            } else {
                parsedPhones.firstOrNull { it.length >= 9 }
            }

            if (!transactionLike) {
                // Never silently swallow a Jaib/Jawali message that contains a subscriber mobile number
                // or a parseable transfer amount — log it to review so the operator sees it clearly.
                if (quickAmount > 0 || !quickPhone.isNullOrBlank()) {
                    OperationLog.review(
                        context,
                        quickAmount,
                        quickPhone ?: "غير محدد",
                        "${prefixNote}رسالة من ${if (isJaib) "Jaib" else "Jawali"} بصيغة غير قياسية؛ تحقق منها أو أعد المعالجة",
                        body,
                        fallbackSim
                    )
                    Log.w(TAG, "Non-standard $senderHint SMS saved for manual review")
                    return true
                }
                return false
            }

            if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                OperationLog.review(
                    context,
                    quickAmount,
                    quickPhone ?: "غير محدد",
                    "${prefixNote}صلاحية إرسال الرسائل SMS غير ممنوحة؛ تعذرت المعالجة التلقائية",
                    body,
                    fallbackSim
                )
                Log.w(TAG, "SEND_SMS permission denied for incoming $senderHint SMS; logged to review")
                return true
            }

            val sim = resolvedSim ?: run {
                OperationLog.review(
                    context,
                    quickAmount,
                    quickPhone ?: "غير محدد",
                    "${prefixNote}تعذر تحديد شريحة SIM المستقبِلة للرسالة تلقائياً؛ يمكنك إعادة المعالجة والإرسال يدوياً",
                    body,
                    SimRouting.SIM1
                )
                Log.w(TAG, "Incoming $senderHint SMS SIM could not be determined; logged to review")
                return true
            }
            val subscriptionId = resolvedSubId ?: run {
                OperationLog.review(
                    context,
                    quickAmount,
                    quickPhone ?: "غير محدد",
                    "${prefixNote}تعذر تحديد اشتراك الإرسال لـ ${SimRouting.label(sim)}؛ يمكنك إعادة المعالجة والإرسال يدوياً",
                    body,
                    sim
                )
                Log.w(TAG, "Incoming $senderHint SMS subscriptionId could not be determined; logged to review")
                return true
            }

            // منع معالجة نفس رسالة SMS مرتين، وهو أهم إجراء لمنع إرسال كرتين بسبب
            // تكرار بث الرسالة من النظام أو إعادة تسليم الـ Intent.
            val fingerprint = fingerprint(originating, displayOriginating, smsTimestamp, body, sim)

            // Categories are SIM-specific. A denomination configured on SIM2 must not
            // be inferred from SIM1 (or vice versa).
            val categories = CardStore.categories(context, sim)
            val configuredAmounts = categories.sortedDescending().joinToString("|") { Pattern.quote(it.toString()) }
            val amountMatch = if (configuredAmounts.isNotBlank())
                Pattern.compile("""(?<!\d)($configuredAmounts)(?!\d)""").matcher(body)
            else null
            val configuredAmount = amountMatch?.let { if (it.find()) it.group(1)?.toIntOrNull() else null }
            val amount = extractTransferAmount(body) ?: configuredAmount
            if (amount == null || amount <= 0) {
                OperationLog.review(context, 0, quickPhone ?: "غير محدد", "${prefixNote}لم يتضح مبلغ التحويل من الرسالة", body, sim)
                Log.w(TAG, "SMS saved for manual review: amount unclear")
                return true
            }

            // Jaib can send a short alternate ID instead of a full phone number; resolve it through the app's mapping.
            val alternate = if (isJaib) findAlternateDestination(context, body, sim) else null
            val destination = if (isJaib) {
                val fullNumber = parsedPhones.lastOrNull { it.length >= 9 }
                fullNumber ?: alternate
            } else {
                parsedPhones.firstOrNull { it.length >= 9 }
            }

            if (destination.isNullOrBlank()) {
                val reason = if (isJaib) "رقم المستفيد مفقود أو الرقم البديل غير مسجل" else "رقم المستفيد غير واضح"
                OperationLog.review(context, amount, "غير محدد", "$prefixNote$reason", body, sim)
                Log.w(TAG, "SMS saved for manual review: destination unclear")
                return true
            }

            // فحص التكرار أولاً بعد التطبيع وتحديد الشريحة والمستفيد حتى لا يُعاد
            // معالجة أو تنبيه رسالة مكررة من الشبكة.
            if (wasAlreadyProcessed(context, fingerprint)) {
                Log.w(TAG, "Duplicate SMS ignored: $fingerprint")
                return false
            }

            // Isolated Delayed-Transfers guard («الحوالات المتأخرة»):
            // Only intercepts when this subscriber already has an active manual card dispatch
            // recorded in «الحوالات المتأخرة». Does nothing at all for all other subscribers.
            if (DelayedTransferManager.interceptIfGuarded(
                    context = context,
                    phone = destination,
                    amount = amount,
                    sim = sim,
                    subscriptionId = subscriptionId,
                    senderLabel = if (isJaib) "محفظة جيب (Jaib)" else "محفظة جوالي (Jawali)",
                    rawBody = rawBody,
                    fingerprint = "sms:$fingerprint",
                    receivedAtMillis = if (smsTimestamp > 0L) smsTimestamp else System.currentTimeMillis()
                )
            ) {
                SmsDedup.markProcessed(context, fingerprint)
                return true
            }

            // Every valid transfer (with or without an active loan or prior credit) is routed
            // into PendingQueue so CardQueueProcessor handles:
            // 1) Active loan deduction and post-loan surplus accumulation,
            // 2) Direct card delivery when stock matches the transfer amount, and
            // 3) Generalized partial credit accumulation for non-loan transfers when no
            //    in-stock card category matches yet (auto-dispensing once cumulative transfers
            //    reach an available denomination, and clearly logging accumulated balance in REVIEW).
            val queued = PendingQueue.enqueue(
                context,
                fingerprint,
                amount,
                destination,
                sim,
                subscriptionId
            )
            if (!queued) {
                Log.w(TAG, "Duplicate/pending SMS ignored: $fingerprint")
                return false
            }

            Log.i(
                TAG,
                "Sale queued: sim=${SimRouting.label(sim)} amount=$amount phone=$destination source=${sourceLabel.ifBlank { "broadcast" }}"
            )
            if (drainSynchronously) {
                CardQueueProcessor.processBlocking(context)
            } else {
                // Non-blocking drain on CardQueueProcessor's dedicated background thread with WakeLock,
                // plus WorkManager safety net so multiple SMS in the same second NEVER block broadcast ingestion.
                CardQueueProcessor.process(context)
            }
            if (ServiceControl.isEnabled(context) &&
                PendingQueue.pending(context).any { it.state == "QUEUED" || it.state == "RETRYABLE" }
            ) {
                CardQueueFlushWorker.schedule(context)
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error ingesting SMS from $originating", e)
            if (isTrustedSender(originating) || isTrustedSender(displayOriginating)) {
                val errText = e.localizedMessage?.trim().orEmpty().ifBlank { e.javaClass.simpleName }
                OperationLog.review(
                    context,
                    extractTransferAmount(body) ?: 0,
                    extractPhones(body).lastOrNull() ?: "غير محدد",
                    "${prefixNote}خطأ غير متوقع أثناء معالجة الرسالة: $errText",
                    body,
                    fallbackSim
                )
            }
            return false
        }
    }

    private fun extractPhones(body: String): List<String> {
        val phoneMatches = phonePattern.matcher(body)
        val phones = mutableListOf<String>()
        while (phoneMatches.find()) {
            phoneMatches.group(1)?.let { phones.add(it) }
        }
        return phones
    }

    private fun handleLoanRequest(context: Context, sender: String, subscriptionId: Int, sim: Int) {
        val phone = LoanManager.normalizePhone(sender)
        // Disabling the service blocks only NEW loan issuance. Existing loans are
        // still collected by CardQueueProcessor during normal purchases.
        if (!LoanManager.isServiceEnabled(context)) {
            if (SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.SERVICE_DISABLED)) {
                sendPlainReply(
                    context,
                    sender,
                    sim,
                    subscriptionId,
                    SalafniMessageTemplates.formatServiceDisabled(context, phone)
                )
            }
            return
        }
        val eligibility = LoanManager.eligibility(context, phone)
        if (!eligibility.eligible) {
            val isAlreadyHasLoan = eligibility.reason.contains("سلفة")
            val templateKey = if (isAlreadyHasLoan) {
                SalafniMessageTemplateKey.ALREADY_HAS_LOAN
            } else {
                SalafniMessageTemplateKey.NOT_ELIGIBLE_PURCHASES
            }
            if (SalafniMessageTemplates.isEnabled(context, templateKey)) {
                val message = if (isAlreadyHasLoan) {
                    SalafniMessageTemplates.formatAlreadyHasLoan(
                        context = context,
                        phone = phone,
                        activeLoan = LoanManager.active(context, phone)
                    )
                } else {
                    SalafniMessageTemplates.formatNotEligiblePurchases(
                        context = context,
                        phone = phone,
                        currentPurchases = eligibility.count
                    )
                }
                sendPlainReply(context, sender, sim, subscriptionId, message)
            }
            return
        }
        if (!SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH)) {
            Log.i(TAG, "Skipped automatic Salafni card dispatch: CARD_DISPATCH template is disabled")
            return
        }
        val sendRoute = SimRouting.resolveForSending(context, sim, subscriptionId)
        if (!sendRoute.isValid) {
            Log.w(TAG, "Loan request skipped before card draw: ${sendRoute.errorMessage}")
            return
        }
        val effectiveSim = sendRoute.sim
        val effectiveSubId = sendRoute.subscriptionId
        val loanId = LoanManager.createPending(context, phone, effectiveSim)
        if (loanId == null) {
            if (SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.REQUEST_IN_PROGRESS)) {
                sendPlainReply(
                    context,
                    sender,
                    effectiveSim,
                    effectiveSubId,
                    SalafniMessageTemplates.formatRequestInProgress(context, phone)
                )
            }
            return
        }
        val card = CardStore.takeFirstCard(context, LoanManager.LOAN_AMOUNT, effectiveSim)
        if (card.isNullOrBlank()) {
            LoanManager.finishRequest(context, loanId, false)
            if (SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.OUT_OF_STOCK)) {
                sendPlainReply(
                    context,
                    sender,
                    effectiveSim,
                    effectiveSubId,
                    SalafniMessageTemplates.formatOutOfStock(context, phone, LoanManager.LOAN_AMOUNT)
                )
            }
            return
        }
        LoanManager.attachCard(context, loanId, card)
        try {
            val message = SalafniMessageTemplates.formatLoanCardDispatch(
                context = context,
                phone = phone,
                amount = LoanManager.LOAN_AMOUNT,
                cardNumber = card
            )
            val loanSendResult = SmsDispatchEngine.submitTrackedSms(
                context = context,
                phone = sender,
                message = message,
                requestedSim = effectiveSim,
                providedSubscriptionId = effectiveSubId,
                trackingId = "loan:$loanId",
                attempt = 0
            ) { partIndex, partCount, _ ->
                Intent(context, LoanSmsSentReceiver::class.java).apply {
                    action = "${StorageConstants.ACTION_PREFIX}.LOAN_SENT.$loanId.$partIndex"
                    putExtra("loan_id", loanId)
                    putExtra("loan_phone", phone)
                    putExtra("loan_card", card)
                    putExtra("loan_sim", effectiveSim)
                    putExtra("loan_amount", LoanManager.LOAN_AMOUNT)
                    putExtra(LoanSmsSentReceiver.EXTRA_PART_INDEX, partIndex)
                    putExtra(LoanSmsSentReceiver.EXTRA_PART_COUNT, partCount)
                }
            }
            if (!loanSendResult.success) {
                throw IllegalStateException(loanSendResult.error)
            }
        } catch (e: Exception) {
            LoanManager.finishRequest(context, loanId, false)
            if (SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.SEND_FAILED)) {
                sendPlainReply(
                    context,
                    sender,
                    effectiveSim,
                    effectiveSubId,
                    SalafniMessageTemplates.formatSendFailed(context, phone, LoanManager.LOAN_AMOUNT)
                )
            }
            Log.e(TAG, "Loan send submission failed", e)
        }
    }

    private fun sendPlainReply(context: Context, phone: String, sim: Int, subscriptionId: Int, message: String) {
        if (message.isBlank()) return
        val result = SmsDispatchEngine.submitPlainSms(context, phone, message, sim, subscriptionId)
        if (!result.success) {
            Log.w(TAG, "Unable to send plain reply: ${result.error}")
        }
    }

    internal fun extractTransferAmount(body: String): Int? {
        val afterKeyword = Pattern.compile(
            """(?:مبلغ|قيمة|تحويل|حول(?:ت)?|استلمت|وصل(?:ني|ك)?|اضيف|ايداع)\s*(?:هو|قد|بمبلغ|لحسابك)?\s*[:：-]?\s*(\d{1,3}(?:,\d{3})+|\d{1,7})(?:\.(\d{1,2}))?(?![\d.])""",
            Pattern.CASE_INSENSITIVE
        )
        afterKeyword.matcher(body).let { matcher ->
            while (matcher.find()) {
                val parsed = parseWholeTransferAmount(matcher.group(1), matcher.group(2))
                if (parsed != null && parsed > 0) return parsed
            }
        }
        val suffix = Pattern.compile(
            """(?<![\d.,])(\d{1,3}(?:,\d{3})+|\d{1,7})(?:\.(\d{1,2}))?\s*(?:ريال\s*يمني|ريال|ريالات|ر\.?\s*ي\.?|yer)(?![a-zA-Z])""",
            Pattern.CASE_INSENSITIVE
        )
        suffix.matcher(body).let { matcher ->
            while (matcher.find()) {
                val parsed = parseWholeTransferAmount(matcher.group(1), matcher.group(2))
                if (parsed != null && parsed > 0) return parsed
            }
        }
        return null
    }

    private fun parseWholeTransferAmount(wholePart: String?, fractionPart: String?): Int? {
        if (wholePart.isNullOrBlank()) return null
        if (!fractionPart.isNullOrBlank() && fractionPart.any { it != '0' }) return null
        return wholePart.replace(",", "").toIntOrNull()?.takeIf { it > 0 }
    }

    private fun normalizeSmsText(value: String): String = normalizeSmsTextStatic(value)

    private fun normalizeDigits(value: String): String = normalizeDigitsStatic(value)

    private fun fingerprint(originating: String, displayOriginating: String, timestamp: Long, body: String, sim: Int): String {
        val raw = "$originating|$displayOriginating|$timestamp|$body|sim=$sim"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun wasAlreadyProcessed(context: Context, fingerprint: String): Boolean =
        SmsDedup.wasProcessed(context, fingerprint)

    private fun markProcessed(context: Context, fingerprint: String) {
        SmsDedup.markProcessed(context, fingerprint)
    }

    private fun normalizeSender(sender: String): String = normalizeSenderStatic(sender)

    private fun isTrustedSender(sender: String): Boolean = isTrustedSenderStatic(sender)

    private fun findAlternateDestination(context: Context, body: String, sim: Int): String? {
        val fromIndex = body.lastIndexOf("من")
        if (fromIndex < 0) return null

        val tail = body.substring(fromIndex + 2)
        val numberPattern = Pattern.compile("""(?<!\d)(\d{4,12})(?!\d)""")
        val matcher = numberPattern.matcher(tail)
        var alternate: String? = null
        while (matcher.find()) alternate = matcher.group(1)

        if (alternate.isNullOrBlank()) return null
        val phone = ContactMap.getPhone(context, alternate, sim)
        Log.d(TAG, "Jaib alternate destination: " + alternate + " -> " + (phone ?: "NOT_MAPPED"))
        return phone
    }
}

// ALKAMEL_SMS_REVIEW_V1
