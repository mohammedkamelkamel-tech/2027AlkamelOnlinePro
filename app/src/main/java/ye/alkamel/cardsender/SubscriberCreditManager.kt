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

enum class CreditMovementType(val storageKey: String, val labelAr: String) {
    ADD_CREDIT("ADD_CREDIT", "إضافة رصيد مستحق"),
    COMBINE_TRANSFER("COMBINE_TRANSFER", "تجميع مع تحويل لاحق"),
    CARD_DISPENSED("CARD_DISPENSED", "خصم وصرف كرت"),
    MANUAL_SETTLEMENT("MANUAL_SETTLEMENT", "تسوية يدوية");

    companion object {
        fun fromStorageKey(raw: String): CreditMovementType =
            entries.firstOrNull { it.storageKey.equals(raw.trim(), ignoreCase = true) } ?: ADD_CREDIT
    }
}

data class SubscriberCreditMovement(
    val id: String,
    val phone: String,
    val type: CreditMovementType,
    val amountDelta: Int,
    val transferAmount: Int = 0,
    val cardAmount: Int = 0,
    val previousBalance: Int = 0,
    val newBalance: Int = 0,
    val sim: Int = SimRouting.SIM1,
    val time: String = "",
    val note: String = "",
    val refId: String = ""
)

data class CreditReverifyStatus(
    val phone: String,
    val currentBalance: Int,
    val bestReadyCategory: Int?,
    val availableCategories: List<Int>,
    val lowestInStockCategory: Int?,
    val pendingQueueCount: Int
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
    private const val MAX_HISTORY_ROWS = 1500

    fun notifyExternalChange() {
        _changes.update { it + 1L }
    }

    private fun file(context: Context): File = File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE)
    private fun historyFile(context: Context): File = File(context.filesDir, StorageConstants.CREDITS_HISTORY_FILE)

    private fun clean(value: String): String =
        value.replace("|", " ").replace("\n", " ").replace("\r", " ")

    fun normalizePhone(raw: String): String = LoanManager.normalizePhone(raw)

    /** Returns the current positive credit balance for [phone], or 0 if none. */
    fun balance(context: Context, phone: String): Int = lock.withLock {
        val normalized = normalizePhone(phone)
        if (normalized.isBlank()) return 0
        read(context).firstOrNull { it.phone == normalized }?.balance?.coerceAtLeast(0) ?: 0
    }

    /** Returns the persisted credit summary record for [phone], if any. */
    fun recordForPhone(context: Context, phone: String): SubscriberCreditRecord? = lock.withLock {
        val normalized = normalizePhone(phone)
        if (normalized.isBlank()) return null
        read(context).firstOrNull { it.phone == normalized }
    }

    /** Returns all subscribers currently holding a positive saved credit balance, newest first. */
    fun allPositive(context: Context): List<SubscriberCreditRecord> = lock.withLock {
        read(context)
            .filter { it.balance > 0 }
            .sortedByDescending { it.updatedTime }
    }

    /** Returns all subscribers in the credit ledger (positive or settled with history), newest first. */
    fun allRecords(context: Context): List<SubscriberCreditRecord> = lock.withLock {
        read(context).sortedByDescending { it.updatedTime }
    }

    /** Total saved credit across all subscribers. */
    fun totalBalance(context: Context): Int = lock.withLock {
        read(context).sumOf { it.balance.coerceAtLeast(0) }
    }

    /**
     * Returns recorded credit movements for [phone], newest first.
     * For pre-existing balances created before movement history was enabled, synthesizes a
     * clear initial entry from the current record so details are never blank.
     */
    fun historyForPhone(context: Context, phone: String): List<SubscriberCreditMovement> = lock.withLock {
        val normalized = normalizePhone(phone)
        if (normalized.isBlank()) return emptyList()
        val entries = readHistory(context)
            .filter { it.phone == normalized }
            .asReversed()
        if (entries.isNotEmpty()) return entries
        val record = read(context).firstOrNull { it.phone == normalized } ?: return emptyList()
        if (record.balance <= 0 && record.lastNote.isBlank()) return emptyList()
        listOf(
            SubscriberCreditMovement(
                id = "legacy_${record.phone}",
                phone = record.phone,
                type = if (record.balance > 0) CreditMovementType.ADD_CREDIT else CreditMovementType.MANUAL_SETTLEMENT,
                amountDelta = record.balance,
                transferAmount = record.balance,
                cardAmount = 0,
                previousBalance = 0,
                newBalance = record.balance,
                sim = SimRouting.normalizeSim(record.sim),
                time = record.updatedTime,
                note = record.lastNote.ifBlank { "رصيد دائن محفوظ للمشترك (${record.balance} ريال)" },
                refId = "legacy"
            )
        )
    }

    /**
     * Re-evaluates [phone]'s current saved credit balance against live SIM 1 inventory and pending queue.
     * Never mutates credit balances or creates artificial credit.
     */
    fun recheckEligibility(context: Context, phone: String): CreditReverifyStatus {
        val normalized = normalizePhone(phone)
        val currentBalance = balance(context, normalized)
        val availableCats = availableCategoriesWithinBalance(context, currentBalance, SimRouting.SIM1)
        val bestReady = availableCats.maxOrNull()
        val lowestInStock = CardStore.categories(context, SimRouting.SIM1)
            .filter { it > 0 && CardStore.count(context, it, SimRouting.SIM1) > 0 }
            .minOrNull()
        val pendingCount = PendingQueue.pending(context).count {
            normalizePhone(it.phone) == normalized
        }
        return CreditReverifyStatus(
            phone = normalized,
            currentBalance = currentBalance,
            bestReadyCategory = bestReady,
            availableCategories = availableCats,
            lowestInStockCategory = lowestInStock,
            pendingQueueCount = pendingCount
        )
    }

    /**
     * Resolves an in-stock card category on [sim] for [availableAmount].
     * - Always checks for an exact match first (`category == availableAmount`, leftover credit = 0).
     * - When [allowLowerCategory] is `true` (subsequent transfer combining with existing subscriber
     *   credit), also selects the largest in-stock category `<= availableAmount` so the card is
     *   dispensed automatically via SIM 1 and any remaining surplus (`availableAmount - category`)
     *   is kept as subscriber credit.
     * - When [allowLowerCategory] is `false` (no prior credit), requires an exact in-stock category
     *   so an out-of-stock denomination (e.g. 200 when only 100 exists) is never silently downgraded.
     */
    fun findBestDeliverableCategory(
        context: Context,
        availableAmount: Int,
        sim: Int,
        allowLowerCategory: Boolean = false
    ): Int? {
        if (availableAmount <= 0) return null
        val safeSim = SimRouting.normalizeSim(sim)
        val categories = CardStore.categories(context, safeSim)
        if (categories.isEmpty()) return null
        if (categories.contains(availableAmount) && CardStore.count(context, availableAmount, safeSim) > 0) {
            return availableAmount
        }
        if (!allowLowerCategory) return null
        return categories
            .asSequence()
            .filter { it in 1..availableAmount && CardStore.count(context, it, safeSim) > 0 }
            .maxOrNull()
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
        appendHistoryLocked(
            context = context,
            movement = SubscriberCreditMovement(
                id = newMovementId(),
                phone = normalized,
                type = if (prev > 0) CreditMovementType.COMBINE_TRANSFER else CreditMovementType.ADD_CREDIT,
                amountDelta = surplusAmount,
                transferAmount = surplusAmount,
                cardAmount = 0,
                previousBalance = prev,
                newBalance = updatedBalance,
                sim = SimRouting.normalizeSim(sim),
                time = nowStr,
                note = clean(resolvedNote),
                refId = clean(refId)
            )
        )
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
        appendHistoryLocked(
            context = context,
            movement = SubscriberCreditMovement(
                id = newMovementId(),
                phone = normalized,
                type = when {
                    deliveredCardAmount > 0 -> CreditMovementType.CARD_DISPENSED
                    transferAfterLoan > 0 && prev > 0 -> CreditMovementType.COMBINE_TRANSFER
                    else -> CreditMovementType.ADD_CREDIT
                },
                amountDelta = delta,
                transferAmount = transferAfterLoan,
                cardAmount = deliveredCardAmount,
                previousBalance = prev,
                newBalance = newBalance,
                sim = SimRouting.normalizeSim(sim),
                time = nowStr,
                note = clean(resolvedNote),
                refId = clean(refId)
            )
        )
        write(context, rows)

        CreditMutationOutcome(
            applied = true,
            alreadyApplied = false,
            previousBalance = prev,
            newBalance = newBalance,
            deltaAmount = delta
        )
    }

    /** Manually clears a subscriber's full saved credit balance (e.g., if refunded in cash by owner). */
    fun clearBalance(context: Context, phone: String): Boolean =
        manualSettle(context = context, phone = phone, amount = Int.MAX_VALUE, note = "").applied

    /**
     * Manually settles (deducts) [amount] from [phone]'s saved credit balance (clamped to current balance)
     * and records a persistent [CreditMovementType.MANUAL_SETTLEMENT] history entry.
     */
    fun manualSettle(
        context: Context,
        phone: String,
        amount: Int,
        note: String = ""
    ): CreditMutationOutcome = lock.withLock {
        val normalized = normalizePhone(phone)
        if (normalized.length < 7 || amount <= 0) return CreditMutationOutcome(applied = false)
        val rows = read(context).toMutableList()
        val idx = rows.indexOfFirst { it.phone == normalized && it.balance > 0 }
        if (idx < 0) return CreditMutationOutcome(applied = false)
        val prev = rows[idx]
        val deducted = minOf(amount, prev.balance)
        val remaining = (prev.balance - deducted).coerceAtLeast(0)
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val trimmedNote = note.trim()
        val resolvedNote = when {
            trimmedNote.isNotEmpty() && remaining == 0 ->
                "تسوية يدوية كاملة ($deducted ريال) • $trimmedNote"
            trimmedNote.isNotEmpty() ->
                "تسوية يدوية ($deducted ريال) • المتبقي: $remaining ريال • $trimmedNote"
            remaining == 0 ->
                "تصفية يدوية للرصيد الدائن (${prev.balance} ريال)"
            else ->
                "تسوية يدوية جزئية ($deducted ريال) • المتبقي: $remaining ريال"
        }
        rows[idx] = prev.copy(
            balance = remaining,
            updatedTime = nowStr,
            lastNote = clean(resolvedNote)
        )
        appendHistoryLocked(
            context = context,
            movement = SubscriberCreditMovement(
                id = newMovementId(),
                phone = normalized,
                type = CreditMovementType.MANUAL_SETTLEMENT,
                amountDelta = -deducted,
                transferAmount = 0,
                cardAmount = 0,
                previousBalance = prev.balance,
                newBalance = remaining,
                sim = SimRouting.normalizeSim(prev.sim),
                time = nowStr,
                note = clean(resolvedNote),
                refId = "manual_${System.currentTimeMillis()}"
            )
        )
        write(context, rows)
        CreditMutationOutcome(
            applied = true,
            alreadyApplied = false,
            previousBalance = prev.balance,
            newBalance = remaining,
            deltaAmount = -deducted
        )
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

    private fun newMovementId(): String =
        "${System.currentTimeMillis()}-${System.nanoTime().toString().takeLast(6)}"

    private fun readHistory(context: Context): List<SubscriberCreditMovement> {
        val f = historyFile(context)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            val p = line.split("|", limit = 12)
            if (p.size < 10) null else {
                val id = p[0].trim()
                val phone = p[1].trim()
                if (id.isBlank() || phone.isBlank()) null else SubscriberCreditMovement(
                    id = id,
                    phone = phone,
                    type = CreditMovementType.fromStorageKey(p[2]),
                    amountDelta = p[3].toIntOrNull() ?: 0,
                    transferAmount = p[4].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    cardAmount = p[5].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    previousBalance = p[6].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    newBalance = p[7].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    sim = p[8].toIntOrNull()?.let { SimRouting.normalizeSim(it) } ?: SimRouting.SIM1,
                    time = p[9],
                    note = p.getOrNull(10).orEmpty(),
                    refId = p.getOrNull(11).orEmpty()
                )
            }
        }
    }

    private fun appendHistoryLocked(context: Context, movement: SubscriberCreditMovement) {
        val existing = readHistory(context).toMutableList()
        existing.add(movement)
        val trimmed = if (existing.size > MAX_HISTORY_ROWS) {
            existing.takeLast(MAX_HISTORY_ROWS)
        } else {
            existing
        }
        val f = historyFile(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(
            trimmed.joinToString("\n") {
                listOf(
                    clean(it.id),
                    clean(it.phone),
                    it.type.storageKey,
                    it.amountDelta,
                    it.transferAmount.coerceAtLeast(0),
                    it.cardAmount.coerceAtLeast(0),
                    it.previousBalance.coerceAtLeast(0),
                    it.newBalance.coerceAtLeast(0),
                    SimRouting.normalizeSim(it.sim),
                    clean(it.time),
                    clean(it.note),
                    clean(it.refId)
                ).joinToString("|")
            } + if (trimmed.isNotEmpty()) "\n" else ""
        )
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText())
            tmp.delete()
        }
    }
}
