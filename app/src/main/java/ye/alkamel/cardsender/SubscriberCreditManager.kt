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

/**
 * Persistent saved surplus / credit balance record for a subscriber phone number.
 * Accumulated when a transfer after loan repayment leaves a surplus that does not yet
 * match a deliverable card, or when combined credit + transfer leaves a remaining surplus.
 */
data class SubscriberCreditRecord(
    val phone: String,
    val balance: Int,
    val sim: Int = SimRouting.SIM1,
    val updatedTime: String = "",
    val lastNote: String = "",
    val appliedRefs: String = ""
)

data class CreditMutationOutcome(
    val applied: Boolean,
    val alreadyApplied: Boolean = false,
    val previousBalance: Int = 0,
    val newBalance: Int = 0,
    val deltaAmount: Int = 0
)

/**
 * Atomic, idempotent persistent ledger for subscriber saved surplus / credit balances
 * («الرصيد الدائن / الفائض المحفوظ»).
 *
 * Guarantees:
 * - Atomic file writes via temp-file + rename so power loss cannot corrupt balances.
 * - Strict per-reference idempotency via [SubscriberCreditRecord.appliedRefs] so duplicate
 *   SMS deliveries or queue retries can NEVER double-add or double-deduct a subscriber's balance.
 */
object SubscriberCreditManager {
    private val lock = ReentrantLock()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()
    private const val MAX_REFS_KEPT = 40

    fun notifyExternalChange() {
        _changes.update { it + 1L }
    }

    private fun file(context: Context): File = File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE)

    private fun clean(value: String): String =
        value.replace("|", " ").replace("\n", " ").replace("\r", " ")

    fun normalizePhone(raw: String): String = LoanManager.normalizePhone(raw)

    /** Returns the current positive credit balance for [phone], or 0 if none. */
    fun balance(context: Context, phone: String): Int = lock.withLock {
        val normalized = normalizePhone(phone)
        if (normalized.isBlank()) return 0
        read(context).firstOrNull { it.phone == normalized }?.balance?.coerceAtLeast(0) ?: 0
    }

    /** Returns all subscribers currently holding a positive saved credit balance, newest first. */
    fun allPositive(context: Context): List<SubscriberCreditRecord> = lock.withLock {
        read(context)
            .filter { it.balance > 0 }
            .sortedByDescending { it.updatedTime }
    }

    /** Total saved credit across all subscribers. */
    fun totalBalance(context: Context): Int = lock.withLock {
        read(context).sumOf { it.balance.coerceAtLeast(0) }
    }

    /**
     * Automatic card delivery from accumulated credit/surplus requires an EXACT match:
     * returns [availableAmount] ONLY if [availableAmount] is a configured card category on [sim]
     * with stock > 0. Never auto-dispenses a smaller denomination when no exact category exists
     * (e.g., 230 riyal remains saved as credit if no 230-riyal card category exists).
     */
    fun findBestDeliverableCategory(context: Context, availableAmount: Int, sim: Int): Int? {
        if (availableAmount <= 0) return null
        val safeSim = SimRouting.normalizeSim(sim)
        val categories = CardStore.categories(context, safeSim)
        if (categories.isEmpty()) return null
        return if (categories.contains(availableAmount) && CardStore.count(context, availableAmount, safeSim) > 0) {
            availableAmount
        } else {
            null
        }
    }

    /**
     * Lists configured in-stock categories on [sim] that can be manually dispensed from [balance]
     * (sorted ascending), e.g., dispensing a 200-riyal card from a 230-riyal credit balance.
     */
    fun availableCategoriesWithinBalance(context: Context, balance: Int, sim: Int): List<Int> {
        if (balance <= 0) return emptyList()
        val safeSim = SimRouting.normalizeSim(sim)
        return CardStore.categories(context, safeSim)
            .filter { it in 1..balance && CardStore.count(context, it, safeSim) > 0 }
            .sorted()
    }

    /**
     * Explanatory SMS suffix when a card is dispensed from saved credit and a positive credit
     * balance still remains (e.g., 200 card from 230 credit -> remaining 30 riyal).
     * Never prints "المتبقي: 0 ريال" while remainingCredit > 0.
     */
    fun buildCreditCardSuffix(remainingCredit: Int): String {
        val safeCredit = remainingCredit.coerceAtLeast(0)
        return if (safeCredit > 0) {
            "\nالرصيد الدائن المتبقي لك: $safeCredit ريال. شكراً لك."
        } else {
            ""
        }
    }

    fun buildCreditCardSuffix(
        context: Context,
        remainingCredit: Int,
        phone: String = "",
        cardAmount: Int = 0
    ): String = SalafniMessageTemplates.formatCreditRemainingSuffix(
        context = context,
        remainingCredit = remainingCredit,
        phone = phone,
        cardAmount = cardAmount
    )

    /**
     * Atomically adds [surplusAmount] to [phone]'s saved credit balance for [refId].
     * Strictly idempotent: repeated calls with the same [refId] do nothing and return [alreadyApplied]=true.
     */
    fun addCreditForReference(
        context: Context,
        phone: String,
        refId: String,
        surplusAmount: Int,
        sim: Int,
        note: String = ""
    ): CreditMutationOutcome = lock.withLock {
        if (surplusAmount <= 0 || refId.isBlank()) return CreditMutationOutcome(applied = false)
        val normalized = normalizePhone(phone)
        if (normalized.length < 7) return CreditMutationOutcome(applied = false)

        val rows = read(context).toMutableList()
        val idx = rows.indexOfFirst { it.phone == normalized }
        val existing = if (idx >= 0) rows[idx] else null

        if (existing != null && hasRef(existing.appliedRefs, refId)) {
            return CreditMutationOutcome(
                applied = true,
                alreadyApplied = true,
                previousBalance = existing.balance,
                newBalance = existing.balance,
                deltaAmount = surplusAmount
            )
        }

        val prev = existing?.balance?.coerceAtLeast(0) ?: 0
        val updatedBalance = prev + surplusAmount
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val updatedRefs = appendRef(existing?.appliedRefs.orEmpty(), refId, "+$surplusAmount")
        val resolvedNote = note.ifBlank {
            "حفظ فائض $surplusAmount ريال (الرصيد الدائن: $updatedBalance ريال)"
        }
        val updatedRecord = SubscriberCreditRecord(
            phone = normalized,
            balance = updatedBalance,
            sim = SimRouting.normalizeSim(sim),
            updatedTime = nowStr,
            lastNote = clean(resolvedNote),
            appliedRefs = updatedRefs
        )

        if (idx >= 0) rows[idx] = updatedRecord else rows.add(updatedRecord)
        write(context, rows)

        CreditMutationOutcome(
            applied = true,
            alreadyApplied = false,
            previousBalance = prev,
            newBalance = updatedBalance,
            deltaAmount = surplusAmount
        )
    }

    /**
     * Atomically settles a combined credit + transfer card purchase for [refId]:
     *   newBalance = (previousBalance + transferAfterLoan - deliveredCardAmount).coerceAtLeast(0)
     * Strictly idempotent per [refId].
     */
    fun settleCombinedForReference(
        context: Context,
        phone: String,
        refId: String,
        transferAfterLoan: Int,
        deliveredCardAmount: Int,
        sim: Int,
        note: String = ""
    ): CreditMutationOutcome = lock.withLock {
        if (refId.isBlank() || transferAfterLoan < 0 || deliveredCardAmount < 0) {
            return CreditMutationOutcome(applied = false)
        }
        val normalized = normalizePhone(phone)
        if (normalized.length < 7) return CreditMutationOutcome(applied = false)

        val rows = read(context).toMutableList()
        val idx = rows.indexOfFirst { it.phone == normalized }
        val existing = if (idx >= 0) rows[idx] else null

        if (existing != null && hasRef(existing.appliedRefs, refId)) {
            return CreditMutationOutcome(
                applied = true,
                alreadyApplied = true,
                previousBalance = existing.balance,
                newBalance = existing.balance,
                deltaAmount = 0
            )
        }

        val prev = existing?.balance?.coerceAtLeast(0) ?: 0
        val newBalance = (prev + transferAfterLoan - deliveredCardAmount).coerceAtLeast(0)
        val delta = newBalance - prev
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val updatedRefs = appendRef(existing?.appliedRefs.orEmpty(), refId, "net=$newBalance")
        val resolvedNote = note.ifBlank {
            if (newBalance > 0) {
                "صرف كرت $deliveredCardAmount ريال • فائض محفوظ: $newBalance ريال"
            } else {
                "تصفير الرصيد الدائن بصرف كرت $deliveredCardAmount ريال"
            }
        }
        val updatedRecord = SubscriberCreditRecord(
            phone = normalized,
            balance = newBalance,
            sim = SimRouting.normalizeSim(sim),
            updatedTime = nowStr,
            lastNote = clean(resolvedNote),
            appliedRefs = updatedRefs
        )

        if (idx >= 0) rows[idx] = updatedRecord else rows.add(updatedRecord)
        write(context, rows)

        CreditMutationOutcome(
            applied = true,
            alreadyApplied = false,
            previousBalance = prev,
            newBalance = newBalance,
            deltaAmount = delta
        )
    }

    /** Manually clears a subscriber's saved credit balance (e.g., if refunded in cash by owner). */
    fun clearBalance(context: Context, phone: String): Boolean = lock.withLock {
        val normalized = normalizePhone(phone)
        val rows = read(context).toMutableList()
        val idx = rows.indexOfFirst { it.phone == normalized && it.balance > 0 }
        if (idx < 0) return false
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val prev = rows[idx]
        rows[idx] = prev.copy(
            balance = 0,
            updatedTime = nowStr,
            lastNote = "تصفية يدوية للرصيد الدائن (${prev.balance} ريال)"
        )
        write(context, rows)
        true
    }

    private fun hasRef(refs: String, refId: String): Boolean {
        if (refs.isBlank() || refId.isBlank()) return false
        val cleanRef = clean(refId).replace(",", "_")
        return refs.split(",").any { token ->
            val trimmed = token.trim()
            trimmed == cleanRef || trimmed.substringBefore("=") == cleanRef
        }
    }

    private fun appendRef(refs: String, refId: String, tag: String): String {
        val cleanRef = clean(refId).replace(",", "_")
        val list = refs.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        if (list.none { it == cleanRef || it.substringBefore("=") == cleanRef }) {
            list.add("$cleanRef=$tag")
        }
        val trimmed = if (list.size > MAX_REFS_KEPT) list.takeLast(MAX_REFS_KEPT) else list
        return trimmed.joinToString(",")
    }

    private fun read(context: Context): List<SubscriberCreditRecord> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            val p = line.split("|", limit = 6)
            if (p.size < 2) null else {
                val phone = p[0].trim()
                val bal = p[1].toIntOrNull()?.coerceAtLeast(0) ?: return@mapNotNull null
                if (phone.isBlank()) null else SubscriberCreditRecord(
                    phone = phone,
                    balance = bal,
                    sim = p.getOrNull(2)?.toIntOrNull()?.let { SimRouting.normalizeSim(it) } ?: SimRouting.SIM1,
                    updatedTime = p.getOrNull(3).orEmpty(),
                    lastNote = p.getOrNull(4).orEmpty(),
                    appliedRefs = p.getOrNull(5).orEmpty()
                )
            }
        }
    }

    private fun write(context: Context, rows: List<SubscriberCreditRecord>) {
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(
            rows.joinToString("\n") {
                listOf(
                    clean(it.phone),
                    it.balance.coerceAtLeast(0),
                    SimRouting.normalizeSim(it.sim),
                    clean(it.updatedTime),
                    clean(it.lastNote),
                    clean(it.appliedRefs)
                ).joinToString("|")
            } + if (rows.isNotEmpty()) "\n" else ""
        )
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText())
            tmp.delete()
        }
        notifyExternalChange()
    }
}
