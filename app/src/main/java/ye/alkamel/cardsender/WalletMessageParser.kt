package ye.alkamel.cardsender

import java.security.MessageDigest
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Result of analyzing a user-pasted wallet SMS template.
 * Learns the exact structure (amount position, sender/payer name position,
 * optional balance position, and static anchors) to validate future incoming SMS.
 */
data class WalletTemplateAnalysis(
    val isValid: Boolean,
    val sampleAmount: Double? = null,
    val sampleAmountText: String = "",
    val sampleSenderName: String = "",
    val sampleRemainingBalance: String? = null,
    val errorReason: String = ""
)

internal data class InternalTemplateAnalysis(
    val publicAnalysis: WalletTemplateAnalysis,
    val compiledMatcher: CompiledTemplateMatcher? = null
)

/**
 * Extracted fields from an incoming wallet transfer SMS (or a pasted subscriber SMS).
 */
data class ParsedWalletTransfer(
    val amount: Double,
    val amountText: String,
    val cardCategory: Int?,
    val senderName: String,
    val normalizedName: String,
    val remainingBalance: String?
)

internal enum class TemplateFieldKind { AMOUNT, NAME, BALANCE }

internal data class TemplateFieldSpan(
    val kind: TemplateFieldKind,
    val start: Int,
    val end: Int,
    val value: String,
    val lineIndex: Int
)

internal data class CompiledTemplateMatcher(
    val fullPattern: Pattern,
    val withoutBalancePattern: Pattern?,
    val fullGroupOrder: List<TemplateFieldKind>,
    val withoutBalanceGroupOrder: List<TemplateFieldKind>,
    val requiredAnchorWords: Set<String>
)

/**
 * Template-aware parser for Arabic/bilingual Yemeni wallet transfer SMS messages.
 *
 * Example supported seamlessly:
 * ```
 * استلمت 100.00
 * من محمد كامل
 * رصيدك1,191.64 ر.ي
 * ```
 * Also supports single-line formats, varied currencies, Arabic-Indic digits,
 * optional remaining balance, and variable amounts/names/balances.
 */
object WalletMessageParser {

    private val numberTokenRegex = Regex("""\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?""")
    private val balanceClauseRegex = Regex(
        """(رصيدك(?:\s+الحالي|\s+المتبقي)?|الرصيد(?:\s+الحالي|\s+المتبقي)?|رصيد(?:\s+الحساب)?|المتبقي|متبقي|balance|bal)\s*[:：\-]?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val amountWithKeywordRegex = Regex(
        """(?:استلمت|تم\s+استلام|وصلتك|وصلني|وصل(?:ت)?|اضيف|تم\s+ايداع|ايداع|حواله|حوالة|تحويل(?:\s+وارد)?|وارد|مبلغ|بمبلغ|بقيمه|بقيمة|قيمه|قيمة|received|credited|amount)\s*(?:مبلغ|بمبلغ|حواله|حوالة|بقيمه|بقيمة|قدرها|قدره|هو|من\s+مبلغ)?\s*[:：\-]?\s*(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val amountWithCurrencyRegex = Regex(
        """(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?:ر\.?\s*ي|ريال|ريالات|yer|ry)\b""",
        RegexOption.IGNORE_CASE
    )
    private val nameClauseRegex = Regex(
        """(?:من\s+حساب|من\s+قبل|من\s+الاخ|اسم\s+المرسل|اسم\s+المحول|المرسل|المحول|بواسطه|بواسطة|من|from|sender)\s*[:：\-]?\s*([^\n\r]+)""",
        RegexOption.IGNORE_CASE
    )
    private val trailingStopInNameRegex = Regex(
        """\s*(?:رصيدك|الرصيد|رصيد|المتبقي|متبقي|بتاريخ|تاريخ|برقم|رقم\s+(?:العمليه|العملية|المرجع|الحواله|الحوالة)|مبلغ|بمبلغ|في\s+\d|على\s+حساب|balance|ref\b|date\b).*""",
        RegexOption.IGNORE_CASE
    )
    private val dateOrTimeOrRefRegex = Regex(
        """\b\d{2,4}[/-]\d{1,2}[/-]\d{1,4}\b|\b\d{1,2}:\d{2}(?::\d{2})?\b|\b\d{6,}\b"""
    )

    fun normalizeDigits(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            append(
                when (ch) {
                    in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                    in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                    '\u066B' -> '.' // Arabic decimal separator
                    '\u066C' -> ',' // Arabic thousands separator
                    else -> ch
                }
            )
        }
    }

    /**
     * Preserves line breaks while normalizing digits, Arabic hamza variants, tashkeel,
     * and collapsing extra horizontal spaces.
     */
    fun normalizeMessageForStructure(raw: String): String {
        val digits = normalizeDigits(raw)
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace(Regex("[\u064B-\u065F\u0670\u0640]"), "") // tashkeel + tatweel
            .replace(Regex("[أإآٱ]"), "ا")
            .replace('ة', 'ه')
            .replace('ى', 'ي')
        return digits.lines()
            .map { line -> line.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /**
     * Keeps clean user-facing Arabic spelling (without normalizing ة->ه or إ->ا),
     * only trimming whitespace and edge punctuation.
     */
    fun cleanDisplayName(rawName: String): String {
        return rawName
            .replace(Regex("[\u064B-\u065F\u0670\u0640]"), "")
            .replace(Regex("[ \\t\\u00A0]+"), " ")
            .trim()
            .trim(':', '：', '-', '–', '—', '.', '،', ',', '/', '|', '«', '»', '"', '\'', '(', ')')
            .trim()
    }

    /** Canonical normalized Arabic/Latin name used for reliable subscriber lookup. */
    fun normalizeArabicName(name: String): String {
        return cleanDisplayName(name)
            .replace(Regex("[أإآٱ]"), "ا")
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
            .trim()
    }

    /**
     * Normalizes a wallet SMS sender ID or phone number for consistent matching.
     * Short codes (e.g. 1212) stay exact; Yemen phone numbers (+967771234567 / 00967771234567 / 771234567)
     * canonicalize to 9-digit local form; alphanumeric IDs (e.g. Kuraimi, Floosak) lowercase without spaces.
     */
    fun normalizeSenderAddress(sender: String): String {
        val cleaned = normalizeDigits(sender)
            .trim()
            .replace(Regex("[\\s\\-()]+"), "")
        if (cleaned.isEmpty()) return ""
        val withoutPlus = cleaned.removePrefix("+")
        val digitsOnly = withoutPlus.all { it.isDigit() }
        if (digitsOnly) {
            val stripped00 = withoutPlus.removePrefix("00")
            if (stripped00.startsWith("967") && stripped00.length == 12 && stripped00[3] == '7') {
                return stripped00.substring(3)
            }
            return stripped00
        }
        return cleaned.lowercase(Locale.ROOT).replace("_", "")
    }

    fun sendersMatch(configuredNormalized: String, incomingAddress: String): Boolean {
        if (configuredNormalized.isBlank() || incomingAddress.isBlank()) return false
        val incomingNorm = normalizeSenderAddress(incomingAddress)
        if (incomingNorm.isBlank()) return false
        return configuredNormalized == incomingNorm
    }

    fun normalizePhone(rawPhone: String): String {
        val cleaned = normalizeDigits(rawPhone).filter { it.isDigit() }
        if (cleaned.startsWith("00967") && cleaned.length == 14) return cleaned.substring(5)
        if (cleaned.startsWith("967") && cleaned.length == 12) return cleaned.substring(3)
        return cleaned
    }

    fun parseNumericAmount(raw: String): Double? {
        val clean = normalizeDigits(raw).replace(",", "").trim()
        val parsed = clean.toDoubleOrNull() ?: return null
        return if (parsed.isFinite() && parsed > 0.0) parsed else null
    }

    fun toExactCardCategory(amount: Double): Int? {
        if (!amount.isFinite() || amount <= 0.0) return null
        val rounded = amount.roundToInt()
        if (rounded <= 0) return null
        return if (abs(amount - rounded.toDouble()) < 0.0001) rounded else null
    }

    /**
     * Analyzes a sample wallet SMS template, extracts its sample fields, and builds
     * a compiled structural matcher for validating incoming transfer SMS messages.
     */
    fun analyzeTemplate(sampleMessage: String): WalletTemplateAnalysis =
        analyzeTemplateInternal(sampleMessage).publicAnalysis

    private fun analyzeTemplateInternal(sampleMessage: String): InternalTemplateAnalysis {
        val rawClean = sampleMessage.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (rawClean.isBlank()) {
            return InternalTemplateAnalysis(
                WalletTemplateAnalysis(
                    isValid = false,
                    errorReason = "أدخل صيغة رسالة الحوالة الواردة من المحفظة"
                )
            )
        }

        val normalized = normalizeMessageForStructure(rawClean)
        val rawLines = rawClean.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val normLines = normalized.lines()

        // 1. Locate optional balance span first so its number is never mistaken for the transfer amount.
        val balanceMatch = balanceClauseRegex.find(normalized)
        val balanceSpan = balanceMatch?.groups?.get(2)?.let { g ->
            TemplateFieldSpan(
                kind = TemplateFieldKind.BALANCE,
                start = g.range.first,
                end = g.range.last + 1,
                value = g.value,
                lineIndex = lineIndexOfOffset(normalized, g.range.first)
            )
        }

        // 2. Locate transfer amount span (excluding the balance number range).
        val amountSpan = findAmountSpan(normalized, balanceSpan)
            ?: return InternalTemplateAnalysis(
                WalletTemplateAnalysis(
                    isValid = false,
                    errorReason = "تعذر التعرف على مبلغ الحوالة في الصيغة؛ تأكد من وجود مبلغ واضح مثل (استلمت 100.00)"
                )
            )

        val parsedAmount = parseNumericAmount(amountSpan.value)
            ?: return InternalTemplateAnalysis(
                WalletTemplateAnalysis(
                    isValid = false,
                    errorReason = "قيمة المبلغ المستخرجة غير صالحة"
                )
            )

        // 3. Locate sender/payer name span (excluding amount and balance ranges).
        val nameSpan = findNameSpan(normalized, amountSpan, balanceSpan)
            ?: return InternalTemplateAnalysis(
                WalletTemplateAnalysis(
                    isValid = false,
                    errorReason = "تعذر التعرف على اسم المحوّل في الصيغة؛ تأكد من وجود سطر أو عبارة مثل (من محمد كامل)"
                )
            )

        // Recover clean display name from original un-normalized text if possible
        val displaySenderName = recoverOriginalDisplayName(rawLines, normLines, nameSpan)
        if (!isPlausibleName(displaySenderName)) {
            return InternalTemplateAnalysis(
                WalletTemplateAnalysis(
                    isValid = false,
                    errorReason = "اسم المحوّل في الصيغة غير واضح؛ تأكد من لصق رسالة حوالة كاملة"
                )
            )
        }

        val compiled = compileMatcher(
            normalizedTemplate = normalized,
            amountSpan = amountSpan,
            nameSpan = nameSpan,
            balanceSpan = balanceSpan
        )

        return InternalTemplateAnalysis(
            publicAnalysis = WalletTemplateAnalysis(
                isValid = true,
                sampleAmount = parsedAmount,
                sampleAmountText = amountSpan.value,
                sampleSenderName = displaySenderName,
                sampleRemainingBalance = balanceSpan?.value
            ),
            compiledMatcher = compiled
        )
    }

    /**
     * Parses an incoming SMS strictly against the wallet's saved template structure.
     * Returns null if the message does not match the wallet transfer format.
     */
    fun parseIncoming(templateSample: String, incomingMessage: String): ParsedWalletTransfer? {
        val analysis = analyzeTemplateInternal(templateSample)
        val matcher = analysis.compiledMatcher ?: return null
        val rawClean = incomingMessage.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (rawClean.isBlank()) return null
        val normalizedIncoming = normalizeMessageForStructure(rawClean)

        // Reject obvious non-credit/debit or OTP messages unless those exact words exist in the user's template
        val normalizedTemplate = normalizeMessageForStructure(templateSample)
        if (isExplicitlyExcludedMessage(normalizedIncoming, normalizedTemplate)) return null

        // Verify key structural anchors from the template exist in the incoming message
        if (matcher.requiredAnchorWords.any { anchor -> !normalizedIncoming.contains(anchor) }) {
            return null
        }

        // Try exact full pattern first, then pattern with optional balance omitted
        val extracted = matchWithPattern(matcher.fullPattern, matcher.fullGroupOrder, normalizedIncoming, rawClean)
            ?: matcher.withoutBalancePattern?.let {
                matchWithPattern(it, matcher.withoutBalanceGroupOrder, normalizedIncoming, rawClean)
            }

        return extracted
    }

    /**
     * Extracts the subscriber's name (and amount/balance) automatically when the user
     * pastes a sample transfer SMS inside the "إضافة مشترك" form.
     */
    fun extractSubscriberFromMessage(
        walletTemplateSample: String,
        pastedSubscriberMessage: String
    ): ParsedWalletTransfer? {
        // First try strict template matching against the wallet's own configured format
        parseIncoming(walletTemplateSample, pastedSubscriberMessage)?.let { return it }

        // If the user pasted a slightly different variation from the same wallet, verify it is still
        // a genuine transfer SMS containing both a valid amount and a valid sender name
        val directAnalysis = analyzeTemplate(pastedSubscriberMessage)
        if (!directAnalysis.isValid || directAnalysis.sampleAmount == null) return null
        val cleanName = cleanDisplayName(directAnalysis.sampleSenderName)
        if (!isPlausibleName(cleanName)) return null

        return ParsedWalletTransfer(
            amount = directAnalysis.sampleAmount,
            amountText = directAnalysis.sampleAmountText,
            cardCategory = toExactCardCategory(directAnalysis.sampleAmount),
            senderName = cleanName,
            normalizedName = normalizeArabicName(cleanName),
            remainingBalance = directAnalysis.sampleRemainingBalance
        )
    }

    /**
     * Generates a deterministic, collision-resistant SHA-256 unique transfer ID to prevent
     * duplicate processing across repeated broadcasts or app restarts.
     */
    fun computeTransferUid(
        walletId: Long,
        normalizedSender: String,
        parsed: ParsedWalletTransfer,
        rawBody: String,
        smsTimestamp: Long
    ): String {
        val normBody = normalizeMessageForStructure(rawBody)
        val canonicalAmount = String.format(Locale.US, "%.2f", parsed.amount)
        val balanceKey = parsed.remainingBalance?.replace(",", "")?.trim().orEmpty()
        // Priority 1: Remaining balance uniquely identifies the ledger state of the transfer
        //             even if a carrier replays the SMS later with a newer timestamp.
        // Priority 2: Reference / transaction number (6+ digits) embedded in the SMS.
        // Priority 3: 60-second timestamp bucket so immediate/delayed carrier retries produce
        //             the exact same UID while a genuine new transfer later produces a fresh UID.
        val referenceId = if (balanceKey.isBlank()) extractReferenceToken(normBody, parsed.amountText) else ""
        val payload = when {
            balanceKey.isNotBlank() ->
                "w=$walletId|s=$normalizedSender|a=$canonicalAmount|n=${parsed.normalizedName}|b=$balanceKey|body=$normBody"
            referenceId.isNotBlank() ->
                "w=$walletId|s=$normalizedSender|a=$canonicalAmount|n=${parsed.normalizedName}|ref=$referenceId|body=$normBody"
            else -> {
                val bucket = if (smsTimestamp > 0L) smsTimestamp / 60_000L else 0L
                "w=$walletId|s=$normalizedSender|a=$canonicalAmount|n=${parsed.normalizedName}|tb=$bucket|body=$normBody"
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun extractReferenceToken(normBody: String, amountText: String): String {
        val cleanAmount = amountText.replace(",", "")
        return Regex("""\b\d{6,}\b""").findAll(normBody)
            .map { it.value }
            .firstOrNull { it != cleanAmount }
            .orEmpty()
    }

    private fun findAmountSpan(normalized: String, balanceSpan: TemplateFieldSpan?): TemplateFieldSpan? {
        fun overlapsBalance(start: Int, end: Int): Boolean {
            if (balanceSpan == null) return false
            return start < balanceSpan.end && end > balanceSpan.start
        }

        // Priority 1: Number directly after a transfer/receive keyword
        amountWithKeywordRegex.findAll(normalized).forEach { match ->
            val g = match.groups[1] ?: return@forEach
            if (!overlapsBalance(g.range.first, g.range.last + 1)) {
                return TemplateFieldSpan(
                    kind = TemplateFieldKind.AMOUNT,
                    start = g.range.first,
                    end = g.range.last + 1,
                    value = g.value,
                    lineIndex = lineIndexOfOffset(normalized, g.range.first)
                )
            }
        }

        // Priority 2: Number followed by currency (ريال / ر.ي / YER) not overlapping balance
        amountWithCurrencyRegex.findAll(normalized).forEach { match ->
            val g = match.groups[1] ?: return@forEach
            if (!overlapsBalance(g.range.first, g.range.last + 1)) {
                return TemplateFieldSpan(
                    kind = TemplateFieldKind.AMOUNT,
                    start = g.range.first,
                    end = g.range.last + 1,
                    value = g.value,
                    lineIndex = lineIndexOfOffset(normalized, g.range.first)
                )
            }
        }

        // Priority 3: First numeric token not overlapping balance
        numberTokenRegex.findAll(normalized).forEach { match ->
            if (!overlapsBalance(match.range.first, match.range.last + 1)) {
                return TemplateFieldSpan(
                    kind = TemplateFieldKind.AMOUNT,
                    start = match.range.first,
                    end = match.range.last + 1,
                    value = match.value,
                    lineIndex = lineIndexOfOffset(normalized, match.range.first)
                )
            }
        }
        return null
    }

    private fun findNameSpan(
        normalized: String,
        amountSpan: TemplateFieldSpan,
        balanceSpan: TemplateFieldSpan?
    ): TemplateFieldSpan? {
        nameClauseRegex.findAll(normalized).forEach { match ->
            val group = match.groups[1] ?: return@forEach
            var rawCandidate = group.value
            val startOffset = group.range.first

            // Trim trailing balance/date/ref clauses if inline on the same line
            val stopMatch = trailingStopInNameRegex.find(rawCandidate)
            if (stopMatch != null) {
                rawCandidate = rawCandidate.substring(0, stopMatch.range.first)
            }

            // Trim trailing punctuation/spaces while preserving exact end offset
            var endTrimmed = rawCandidate.length
            while (endTrimmed > 0 && rawCandidate[endTrimmed - 1] in " \t:：-–—.،,/|") {
                endTrimmed--
            }
            var startTrimmed = 0
            while (startTrimmed < endTrimmed && rawCandidate[startTrimmed] in " \t:：-–—") {
                startTrimmed++
            }
            val candidate = rawCandidate.substring(startTrimmed, endTrimmed)
            val spanStart = startOffset + startTrimmed
            val spanEnd = startOffset + endTrimmed

            // Ensure name span does not overlap amount or balance
            val overlapsAmount = spanStart < amountSpan.end && spanEnd > amountSpan.start
            val overlapsBalance = balanceSpan != null && spanStart < balanceSpan.end && spanEnd > balanceSpan.start
            if (!overlapsAmount && !overlapsBalance && isPlausibleName(candidate)) {
                return TemplateFieldSpan(
                    kind = TemplateFieldKind.NAME,
                    start = spanStart,
                    end = spanEnd,
                    value = candidate,
                    lineIndex = lineIndexOfOffset(normalized, spanStart)
                )
            }
        }
        return null
    }

    private fun compileMatcher(
        normalizedTemplate: String,
        amountSpan: TemplateFieldSpan,
        nameSpan: TemplateFieldSpan,
        balanceSpan: TemplateFieldSpan?
    ): CompiledTemplateMatcher {
        val spans = listOfNotNull(amountSpan, nameSpan, balanceSpan).sortedBy { it.start }
        val (fullRegex, fullOrder) = buildRegexFromSpans(normalizedTemplate, spans)

        // Also build a variant without the balance line/segment so if an incoming SMS omits
        // the optional balance ("الرصيد المتبقي في المحفظة، إذا كان موجودًا"), it still matches!
        val withoutBalancePair = if (balanceSpan != null) {
            val lines = normalizedTemplate.lines()
            if (lines.size >= 2 && balanceSpan.lineIndex in lines.indices &&
                balanceSpan.lineIndex != amountSpan.lineIndex &&
                balanceSpan.lineIndex != nameSpan.lineIndex
            ) {
                val trimmedTemplate = lines.filterIndexed { index, _ -> index != balanceSpan.lineIndex }
                    .joinToString("\n")
                val reAmount = findAmountSpan(trimmedTemplate, null)
                val reName = if (reAmount != null) findNameSpan(trimmedTemplate, reAmount, null) else null
                if (reAmount != null && reName != null) {
                    val subSpans = listOf(reAmount, reName).sortedBy { it.start }
                    buildRegexFromSpans(trimmedTemplate, subSpans)
                } else null
            } else null
        } else null

        // Collect static Arabic/Latin anchor words around amount and name (e.g. "استلمت", "من")
        val anchors = extractAnchorWords(normalizedTemplate, amountSpan, nameSpan)

        return CompiledTemplateMatcher(
            fullPattern = Pattern.compile(fullRegex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE),
            withoutBalancePattern = withoutBalancePair?.first?.let {
                Pattern.compile(it, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
            },
            fullGroupOrder = fullOrder,
            withoutBalanceGroupOrder = withoutBalancePair?.second.orEmpty(),
            requiredAnchorWords = anchors
        )
    }

    private fun buildRegexFromSpans(
        template: String,
        spans: List<TemplateFieldSpan>
    ): Pair<String, List<TemplateFieldKind>> {
        val sb = StringBuilder("^\\s*")
        val order = mutableListOf<TemplateFieldKind>()
        var cursor = 0
        for (span in spans) {
            if (span.start > cursor) {
                val staticChunk = template.substring(cursor, span.start)
                sb.append(staticChunkToRegex(staticChunk))
            }
            when (span.kind) {
                TemplateFieldKind.AMOUNT -> {
                    sb.append("""(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""")
                }
                TemplateFieldKind.NAME -> {
                    sb.append("""([^\n]+?)""")
                }
                TemplateFieldKind.BALANCE -> {
                    sb.append("""(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""")
                }
            }
            order.add(span.kind)
            cursor = span.end
        }
        if (cursor < template.length) {
            sb.append(staticChunkToRegex(template.substring(cursor)))
        }
        sb.append("\\s*$")
        return sb.toString() to order
    }

    /**
     * Converts static literal template text into a flexible yet structurally faithful regex:
     * - Allows optional whitespace between words and numbers (e.g. "رصيدك1,191.64" vs "رصيدك 1,191.64")
     * - Treats newlines as flexible line breaks or spaces
     * - Generalizes variable dates/times/reference numbers inside static segments
     */
    private fun staticChunkToRegex(chunk: String): String {
        if (chunk.isEmpty()) return ""
        val out = StringBuilder()
        var idx = 0
        val matches = dateOrTimeOrRefRegex.findAll(chunk).toList()
        for (m in matches) {
            if (m.range.first > idx) {
                out.append(escapeStaticText(chunk.substring(idx, m.range.first)))
            }
            out.append("""[\d/:\-]+""")
            idx = m.range.last + 1
        }
        if (idx < chunk.length) {
            out.append(escapeStaticText(chunk.substring(idx)))
        }
        return out.toString()
    }

    private fun escapeStaticText(text: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '\n' -> {
                    sb.append("""\s*\n\s*""")
                    i++
                }
                ch.isWhitespace() -> {
                    while (i < text.length && text[i].isWhitespace() && text[i] != '\n') i++
                    sb.append("""\s+""")
                }
                else -> {
                    val start = i
                    while (i < text.length && !text[i].isWhitespace()) i++
                    sb.append(Pattern.quote(text.substring(start, i)))
                    // If this word directly touches the end of the static chunk (adjacent to a capture group,
                    // like "رصيدك" right before "1,191.64"), allow optional horizontal spaces!
                    if (i == text.length) {
                        sb.append("""[ \t]*""")
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun matchWithPattern(
        pattern: Pattern,
        groupOrder: List<TemplateFieldKind>,
        normalizedIncoming: String,
        rawIncoming: String
    ): ParsedWalletTransfer? {
        val matcher = pattern.matcher(normalizedIncoming)
        if (!matcher.find()) return null

        var amountText: String? = null
        var normNameText: String? = null
        var balanceText: String? = null
        var nameStart = -1
        var nameEnd = -1

        groupOrder.forEachIndexed { idx, kind ->
            val groupIndex = idx + 1
            if (groupIndex <= matcher.groupCount()) {
                val value = matcher.group(groupIndex)?.trim().orEmpty()
                when (kind) {
                    TemplateFieldKind.AMOUNT -> amountText = value
                    TemplateFieldKind.NAME -> {
                        normNameText = value
                        nameStart = matcher.start(groupIndex)
                        nameEnd = matcher.end(groupIndex)
                    }
                    TemplateFieldKind.BALANCE -> balanceText = value.ifBlank { null }
                }
            }
        }

        val amount = amountText?.let { parseNumericAmount(it) } ?: return null
        val rawNormName = normNameText?.trim().orEmpty()
        if (!isPlausibleName(rawNormName)) return null

        // Recover original un-normalized Arabic display spelling from rawIncoming line if available
        val rawLines = rawIncoming.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val normLines = normalizedIncoming.lines()
        val displayName = if (nameStart >= 0 && nameEnd > nameStart) {
            val lineIdx = lineIndexOfOffset(normalizedIncoming, nameStart)
            recoverOriginalDisplayName(
                rawLines = rawLines,
                normLines = normLines,
                nameSpan = TemplateFieldSpan(TemplateFieldKind.NAME, nameStart, nameEnd, rawNormName, lineIdx)
            )
        } else cleanDisplayName(rawNormName)

        if (!isPlausibleName(displayName)) return null

        return ParsedWalletTransfer(
            amount = amount,
            amountText = amountText.orEmpty(),
            cardCategory = toExactCardCategory(amount),
            senderName = displayName,
            normalizedName = normalizeArabicName(displayName),
            remainingBalance = balanceText
        )
    }

    private fun recoverOriginalDisplayName(
        rawLines: List<String>,
        normLines: List<String>,
        nameSpan: TemplateFieldSpan
    ): String {
        val rawLine = rawLines.getOrNull(nameSpan.lineIndex)
        val normLine = normLines.getOrNull(nameSpan.lineIndex)
        if (rawLine != null && normLine != null) {
            val normMatch = nameClauseRegex.find(normLine)
            val rawMatch = nameClauseRegex.find(normalizeDigits(rawLine).replace(Regex("[أإآٱ]"), "ا"))
            if (normMatch != null && rawMatch != null) {
                val prefixLen = rawMatch.groups[1]?.range?.first ?: -1
                if (prefixLen in 0 until rawLine.length) {
                    val rawCandidate = rawLine.substring(prefixLen)
                    val stop = trailingStopInNameRegex.find(normalizeMessageForStructure(rawCandidate))
                    val sliced = if (stop != null && stop.range.first <= rawCandidate.length) {
                        rawCandidate.substring(0, stop.range.first)
                    } else rawCandidate
                    val cleaned = cleanDisplayName(sliced)
                    if (isPlausibleName(cleaned) && normalizeArabicName(cleaned) == normalizeArabicName(nameSpan.value)) {
                        return cleaned
                    }
                }
            }
        }
        return cleanDisplayName(nameSpan.value)
    }

    private fun extractAnchorWords(
        normalizedTemplate: String,
        amountSpan: TemplateFieldSpan,
        nameSpan: TemplateFieldSpan
    ): Set<String> {
        val lines = normalizedTemplate.lines()
        val anchors = linkedSetOf<String>()
        listOf(amountSpan, nameSpan).forEach { span ->
            val line = lines.getOrNull(span.lineIndex).orEmpty()
            val lineStart = lineStartOffset(normalizedTemplate, span.lineIndex)
            val relStart = (span.start - lineStart).coerceIn(0, line.length)
            val prefix = line.substring(0, relStart).trim()
            val firstWord = prefix.split(Regex("\\s+")).firstOrNull { it.length >= 2 && it.any(Char::isLetter) }
            if (!firstWord.isNullOrBlank()) {
                anchors.add(firstWord)
            }
        }
        return anchors
    }

    private fun isExplicitlyExcludedMessage(normalizedIncoming: String, normalizedTemplate: String): Boolean {
        val negativeKeywords = listOf(
            "رمز التحقق", "كود التحقق", "otp", "كلمه المرور", "كلمه السر",
            "تم خصم", "خصم مبلغ", "سحب مبلغ", "حولت مبلغ", "تم ارسال مبلغ"
        )
        return negativeKeywords.any { kw ->
            normalizedIncoming.contains(kw, ignoreCase = true) &&
                !normalizedTemplate.contains(kw, ignoreCase = true)
        }
    }

    private fun isPlausibleName(candidate: String): Boolean {
        val clean = cleanDisplayName(candidate)
        if (clean.length < 2) return false
        val letterCount = clean.count { it.isLetter() }
        return letterCount >= 2
    }

    private fun lineIndexOfOffset(text: String, offset: Int): Int {
        var line = 0
        val limit = offset.coerceIn(0, text.length)
        for (i in 0 until limit) {
            if (text[i] == '\n') line++
        }
        return line
    }

    private fun lineStartOffset(text: String, lineIndex: Int): Int {
        if (lineIndex <= 0) return 0
        var current = 0
        for (i in text.indices) {
            if (text[i] == '\n') {
                current++
                if (current == lineIndex) return i + 1
            }
        }
        return text.length
    }
}
