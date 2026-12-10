package ye.alkamel.cardsender

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class LoanRecord(
    val id: String,
    val phone: String,
    val card: String,
    val sim: Int,
    val time: String,
    val status: String,
    val settlementQueueId: String = "",
    val amount: Int = LoanManager.LOAN_AMOUNT,
    val source: String = LoanManager.SOURCE_AUTO,
    val remainingAmount: Int = if (status == "PAID") 0 else amount,
    val lastPaymentNote: String = ""
) {
    val isManual: Boolean get() = source == LoanManager.SOURCE_MANUAL
    val effectiveRemaining: Int get() = if (status == "PAID") 0 else remainingAmount.coerceIn(0, amount)
    val paidAmount: Int get() = (amount - effectiveRemaining).coerceAtLeast(0)
    val hasPartialPayments: Boolean
        get() = status in listOf("ACTIVE", "SETTLING") && paidAmount > 0 && effectiveRemaining > 0
}

data class LoanEligibility(val eligible: Boolean, val count: Int, val reason: String)

data class LoanDeductionOutcome(
    val applied: Boolean,
    val alreadyApplied: Boolean = false,
    val loanId: String = "",
    val originalLoanAmount: Int = 0,
    val deductedAmount: Int = 0,
    val remainingAmount: Int = 0,
    val fullyPaid: Boolean = false,
    val isManual: Boolean = false
)

/** Persistent, idempotent loan ledger. A loan becomes ACTIVE only after Android confirms SMS delivery. */
object LoanManager {
    const val LOAN_AMOUNT = 100
    const val REQUIRED_PURCHASES = 10
    const val SOURCE_AUTO = "AUTO"
    const val SOURCE_MANUAL = "MANUAL"
    private val lock = ReentrantLock()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()
    private const val PREFS_NAME = StorageConstants.PREF_SALFNI_SETTINGS
    private const val KEY_SERVICE_ENABLED = "service_enabled"

    fun notifyExternalChange() {
        _changes.update { it + 1L }
    }

    /** New-loan issuance can be paused independently from repayment collection. */
    fun isServiceEnabled(context: Context): Boolean = context
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_SERVICE_ENABLED, true)

    fun setServiceEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply()
        notifyExternalChange()
    }

    /** Standardized explanatory SMS sent to the subscriber when a loan deduction occurs (partial or full). */
    fun buildDeductionNoticeSms(deductedAmount: Int, remainingAmount: Int): String {
        val safeDeducted = deductedAmount.coerceAtLeast(0)
        val safeRemaining = remainingAmount.coerceAtLeast(0)
        return if (safeRemaining > 0) {
            "تم خصم $safeDeducted ريال من السلفة، المتبقي: $safeRemaining ريال."
        } else {
            "شبكة الكامل: تم خصم $safeDeducted ريال وسداد كامل السلفة (المتبقي 0)."
        }
    }

    /** Context-aware loan deduction SMS using the operator's saved Salafni templates. */
    fun buildDeductionNoticeSms(
        context: Context,
        deductedAmount: Int,
        remainingAmount: Int,
        phone: String = ""
    ): String = SalafniMessageTemplates.formatLoanDeductionNotice(
        context = context,
        deductedAmount = deductedAmount,
        remainingAmount = remainingAmount,
        phone = phone
    )

    /** Combined card delivery + loan deduction SMS using the operator's saved Salafni template. */
    fun buildCardWithLoanDeductionSms(
        context: Context,
        cardAmount: Int,
        cardNumber: String,
        deductedLoanAmount: Int,
        phone: String = "",
        remainingCredit: Int = 0
    ): String = SalafniMessageTemplates.formatCardWithLoanDeduction(
        context = context,
        cardAmount = cardAmount,
        cardNumber = cardNumber,
        deductedLoanAmount = deductedLoanAmount,
        phone = phone,
        remainingCredit = remainingCredit
    )

    /** Suffix appended to a surplus card SMS when the transfer fully settled an active loan. */
    fun buildRepaymentCardSuffix(deductedAmount: Int, remainingCredit: Int = 0): String {
        val safeDeducted = deductedAmount.coerceAtLeast(0)
        val safeCredit = remainingCredit.coerceAtLeast(0)
        return if (safeCredit > 0) {
            "\nتم خصم $safeDeducted ريال وتم سداد كامل السلفة، وتبقى لك رصيد دائن: $safeCredit ريال. شكراً لاستخدامك شبكة الكامل."
        } else {
            "\nتم خصم $safeDeducted ريال وتم سداد كامل السلفة التي عليك (المتبقي: 0 ريال). شكراً لاستخدامك شبكة الكامل."
        }
    }

    private fun file(context: Context) = File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE)
    private fun clean(value: String) = value.replace("|", " ").replace("\n", " ").replace("\r", " ")

    fun normalizePhone(raw: String): String {
        val digits = buildString(raw.length) {
            raw.forEach { ch ->
                when (ch) {
                    in '0'..'9' -> append(ch)
                    in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                    in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                }
            }
        }
        return if (digits.startsWith("967") && digits.length >= 12) digits.takeLast(9) else digits.takeLast(9)
    }

    private fun findRecordedDeduction(refs: String, refId: String): Int? {
        if (refId.isBlank() || refs.isBlank()) return null
        for (rawToken in refs.split(",")) {
            val token = rawToken.trim()
            if (token.isEmpty()) continue
            if (token == refId) return -1
            val eqIdx = token.indexOf('=')
            if (eqIdx > 0 && token.substring(0, eqIdx) == refId) {
                return token.substring(eqIdx + 1).toIntOrNull() ?: -1
            }
        }
        return null
    }

    private fun appendDeductionRef(refs: String, refId: String, deductedAmount: Int): String {
        if (refId.isBlank()) return refs
        val cleanRef = clean(refId).replace(",", "_")
        val tokens = refs.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val alreadyExists = tokens.any { it == cleanRef || it.substringBefore("=") == cleanRef }
        if (!alreadyExists) {
            tokens.add("$cleanRef=$deductedAmount")
        }
        return tokens.joinToString(",")
    }

    private fun read(context: Context): List<LoanRecord> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            val p = line.split("|", limit = 11)
            if (p.size < 6) null else {
                val status = p[5]
                val parsedAmount = p.getOrNull(7)?.toIntOrNull()?.takeIf { it > 0 } ?: LOAN_AMOUNT
                val rawSource = p.getOrNull(8)?.trim()?.uppercase(Locale.US)
                val parsedSource = when (rawSource) {
                    SOURCE_MANUAL -> SOURCE_MANUAL
                    SOURCE_AUTO -> SOURCE_AUTO
                    else -> if (parsedAmount != LOAN_AMOUNT) SOURCE_MANUAL else SOURCE_AUTO
                }
                val parsedRemaining = p.getOrNull(9)?.toIntOrNull()?.coerceIn(0, parsedAmount)
                    ?: if (status == "PAID") 0 else parsedAmount
                val parsedNote = p.getOrNull(10).orEmpty()
                LoanRecord(
                    id = p[0],
                    phone = p[1],
                    card = p[2],
                    sim = p[3].toIntOrNull() ?: 1,
                    time = p[4],
                    status = status,
                    settlementQueueId = p.getOrNull(6).orEmpty(),
                    amount = parsedAmount,
                    source = parsedSource,
                    remainingAmount = if (status == "PAID") 0 else parsedRemaining,
                    lastPaymentNote = parsedNote
                )
            }
        }
    }

    private fun write(context: Context, rows: List<LoanRecord>) {
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(rows.joinToString("\n") {
            listOf(
                it.id,
                it.phone,
                it.card,
                it.sim,
                it.time,
                it.status,
                it.settlementQueueId,
                it.amount,
                it.source,
                it.effectiveRemaining,
                clean(it.lastPaymentNote)
            ).joinToString("|")
        } + if (rows.isNotEmpty()) "\n" else "")
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText())
            tmp.delete()
        }
        notifyExternalChange()
    }

    fun records(context: Context): List<LoanRecord> = lock.withLock { read(context).sortedByDescending { it.time } }

    fun active(context: Context, phone: String): LoanRecord? = lock.withLock {
        val normalized = normalizePhone(phone)
        read(context).lastOrNull { it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING") }
    }

    fun hasPending(context: Context, phone: String): Boolean = lock.withLock {
        val normalized = normalizePhone(phone)
        read(context).any { it.phone == normalized && it.status == "PENDING" }
    }

    fun eligibility(context: Context, phone: String): LoanEligibility {
        val normalized = normalizePhone(phone)
        if (normalized.length != 9 || !normalized.startsWith("7")) return LoanEligibility(false, 0, "رقم الجوال غير صالح")
        val rows = lock.withLock { read(context).filter { it.phone == normalized } }
        // Eligibility is lifetime successful purchases: repayment must not reset the
        // customer's qualification counter or require another batch of ten cards.
        val count = SaleCounter.count(context, normalized)
        val existing = rows.lastOrNull { it.status in listOf("ACTIVE", "SETTLING", "PENDING") }
        return when {
            existing?.status == "ACTIVE" || existing?.status == "SETTLING" -> LoanEligibility(false, count, "عليك سلفة سابقة لم تُسدد")
            existing?.status == "PENDING" -> LoanEligibility(false, count, "طلب السلفة قيد المعالجة")
            count < REQUIRED_PURCHASES -> LoanEligibility(false, count, "يجب شراء 10 كروت على الأقل")
            else -> LoanEligibility(true, count, "")
        }
    }

    fun createPending(context: Context, phone: String, sim: Int): String? = lock.withLock {
        // Re-check inside the ledger operation to close the race with a UI toggle.
        if (!isServiceEnabled(context)) return null
        val normalized = normalizePhone(phone)
        val rows = read(context)
        // Keep the ten-purchase qualification after repayment; count all confirmed sales.
        val count = SaleCounter.count(context, normalized)
        if (normalized.length != 9 || count < REQUIRED_PURCHASES) return null
        if (rows.any { it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING", "PENDING") }) return null
        val id = "LN-${System.currentTimeMillis()}-${System.nanoTime().toString().takeLast(5)}"
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        write(
            context,
            rows + LoanRecord(
                id = id,
                phone = normalized,
                card = "",
                sim = SimRouting.normalizeSim(sim),
                time = time,
                status = "PENDING",
                settlementQueueId = "",
                amount = LOAN_AMOUNT,
                source = SOURCE_AUTO,
                remainingAmount = LOAN_AMOUNT
            )
        )
        id
    }

    /**
     * Manual owner-only exception from «إرسال / بيع كرت سريع»:
     * allows issuing a deferred loan for ANY chosen card denomination while still preventing
     * concurrent duplicate loans for the same phone number. Subscriber SMS requests («سلفني»)
     * MUST continue using [createPending] which strictly enforces [LOAN_AMOUNT] (100 riyal).
     */
    fun createManualPending(context: Context, phone: String, sim: Int, amount: Int): String? = lock.withLock {
        if (amount <= 0) return null
        val normalized = normalizePhone(phone)
        if (normalized.length < 7) return null
        val rows = read(context)
        if (rows.any { it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING", "PENDING") }) return null
        val id = "LN-${System.currentTimeMillis()}-${System.nanoTime().toString().takeLast(5)}"
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        write(
            context,
            rows + LoanRecord(
                id = id,
                phone = normalized,
                card = "",
                sim = SimRouting.normalizeSim(sim),
                time = time,
                status = "PENDING",
                settlementQueueId = "",
                amount = amount,
                source = SOURCE_MANUAL,
                remainingAmount = amount
            )
        )
        id
    }

    fun attachCard(context: Context, id: String, card: String): Boolean = lock.withLock {
        val rows = read(context)
        if (rows.none { it.id == id && it.status == "PENDING" }) return false
        write(context, rows.map { if (it.id == id) it.copy(card = clean(card)) else it })
        true
    }

    fun isPendingRequest(context: Context, id: String): Boolean = lock.withLock {
        read(context).any { it.id == id && it.status == "PENDING" }
    }

    fun finishRequest(context: Context, id: String, success: Boolean) = lock.withLock {
        val rows = read(context)
        write(
            context,
            rows.map {
                if (it.id == id && it.status == "PENDING") {
                    it.copy(
                        status = if (success) "ACTIVE" else "FAILED",
                        remainingAmount = if (success) it.amount else 0
                    )
                } else it
            }
        )
    }

    fun reserveSettlement(context: Context, phone: String, queueId: String): Boolean = lock.withLock {
        val normalized = normalizePhone(phone)
        val rows = read(context)
        if (rows.none { it.phone == normalized && it.status == "ACTIVE" }) return false
        write(
            context,
            rows.map {
                if (it.phone == normalized && it.status == "ACTIVE") {
                    it.copy(status = "SETTLING", card = "SETTLE:$queueId")
                } else it
            }
        )
        true
    }

    /**
     * Atomically applies a partial or full deduction against the subscriber's active loan.
     * Strictly idempotent per [refId]: repeated calls with the same [refId] return the prior
     * outcome without ever deducting twice or touching a newer loan created afterward.
     */
    fun applyDeductionForReference(
        context: Context,
        phone: String,
        refId: String,
        purchaseAmount: Int
    ): LoanDeductionOutcome = lock.withLock {
        if (purchaseAmount <= 0 || refId.isBlank()) return LoanDeductionOutcome(applied = false)
        val normalized = normalizePhone(phone)
        val rows = read(context)

        // Idempotency guard: if this transaction reference was already applied to ANY loan
        // for this phone, return its outcome without deducting again.
        val alreadyMatched = rows.lastOrNull {
            it.phone == normalized && findRecordedDeduction(it.settlementQueueId, refId) != null
        }
        if (alreadyMatched != null) {
            val prevDeducted = findRecordedDeduction(alreadyMatched.settlementQueueId, refId)
                ?.takeIf { it > 0 } ?: purchaseAmount.coerceAtMost(alreadyMatched.amount)
            return LoanDeductionOutcome(
                applied = true,
                alreadyApplied = true,
                loanId = alreadyMatched.id,
                originalLoanAmount = alreadyMatched.amount,
                deductedAmount = prevDeducted,
                remainingAmount = alreadyMatched.effectiveRemaining,
                fullyPaid = alreadyMatched.status == "PAID" || alreadyMatched.effectiveRemaining == 0,
                isManual = alreadyMatched.isManual
            )
        }

        val matching = rows.lastOrNull { it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING") }
            ?: return LoanDeductionOutcome(applied = false)

        val currentRemaining = matching.effectiveRemaining.takeIf { it > 0 } ?: matching.amount
        val deducted = minOf(purchaseAmount, currentRemaining)
        val newRemaining = (currentRemaining - deducted).coerceAtLeast(0)
        val fullyPaid = newRemaining == 0
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val updatedRefs = appendDeductionRef(matching.settlementQueueId, refId, deducted)
        val note = if (fullyPaid) {
            "سداد كامل (آخر خصم $deducted ريال)"
        } else {
            "آخر خصم: $deducted ريال • المتبقي: $newRemaining ريال"
        }

        write(
            context,
            rows.map {
                if (it.id == matching.id) {
                    it.copy(
                        status = if (fullyPaid) "PAID" else "ACTIVE",
                        time = nowStr,
                        settlementQueueId = updatedRefs,
                        remainingAmount = newRemaining,
                        lastPaymentNote = note
                    )
                } else it
            }
        )

        LoanDeductionOutcome(
            applied = true,
            alreadyApplied = false,
            loanId = matching.id,
            originalLoanAmount = matching.amount,
            deductedAmount = deducted,
            remainingAmount = newRemaining,
            fullyPaid = fullyPaid,
            isManual = matching.isManual
        )
    }

    /** Finalize full repayment for one queue transaction. Repeated calls are idempotent. */
    fun markPaidForQueue(context: Context, phone: String, queueId: String): Boolean = lock.withLock {
        val normalized = normalizePhone(phone)
        val rows = read(context)
        // If this queue already settled an older loan, never let a delayed retry
        // accidentally settle a newer loan for the same phone.
        if (rows.any { it.phone == normalized && findRecordedDeduction(it.settlementQueueId, queueId) != null }) return true
        val matching = rows.lastOrNull { it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING") }
            ?: return false
        val paidAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val settledAmount = matching.effectiveRemaining.takeIf { it > 0 } ?: matching.amount
        write(
            context,
            rows.map {
                if (it.id == matching.id) {
                    it.copy(
                        status = "PAID",
                        time = paidAt,
                        settlementQueueId = appendDeductionRef(it.settlementQueueId, queueId, settledAmount),
                        remainingAmount = 0,
                        lastPaymentNote = "سداد كامل ($settledAmount ريال)"
                    )
                } else it
            }
        )
        true
    }

    fun markPaid(context: Context, phone: String): Boolean = lock.withLock {
        val normalized = normalizePhone(phone)
        val rows = read(context)
        if (rows.none { it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING") }) return false
        val paidAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        write(
            context,
            rows.map {
                if (it.phone == normalized && it.status in listOf("ACTIVE", "SETTLING")) {
                    it.copy(
                        status = "PAID",
                        time = paidAt,
                        remainingAmount = 0,
                        lastPaymentNote = "سداد يدوي (${it.effectiveRemaining} ريال)"
                    )
                } else it
            }
        )
        true
    }

    fun activeLoans(context: Context): List<LoanRecord> = records(context).filter { it.status in listOf("ACTIVE", "SETTLING") }
    fun customerCounts(context: Context): List<Pair<String, Int>> = SaleCounter.all(context)

    /** Removes only closed historical loan records; active, settling and pending loans are never touched. */
    fun deleteClosedHistoryPhones(context: Context, phones: Set<String>): Int = lock.withLock {
        val normalized = phones.map { normalizePhone(it) }.toSet()
        val rows = read(context)
        val filtered = rows.filterNot { it.phone in normalized && it.status in listOf("PAID", "FAILED") }
        val removed = rows.size - filtered.size
        if (removed > 0) write(context, filtered)
        removed
    }
}
