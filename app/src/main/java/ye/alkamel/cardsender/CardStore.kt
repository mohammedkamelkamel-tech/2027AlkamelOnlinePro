package ye.alkamel.cardsender

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class Sale(
    val time: String,
    val amount: Int,
    val phone: String,
    val card: String,
    val sim: Int = 1
)

object CardStore {
    private const val PREFS = StorageConstants.PREF_CARD_CATEGORIES
    private const val KEY_CATEGORIES = "categories"
    private const val PREF_ALLOCATIONS = StorageConstants.PREF_ALLOCATIONS_LEDGER
    private const val KEY_ALLOCATED_CARDS = "allocated_cards_global"
    private val defaultAmounts = listOf(99, 100, 200, 245, 250, 500)
    private val lock = ReentrantLock()

    private const val CATEGORY_KEY = "categories_sim1"
    private const val SIM_DIR_NAME = "sim1"

    fun categories(context: Context): List<Int> = categories(context, SimRouting.DEFAULT_SIM)

    fun categories(context: Context, sim: Int): List<Int> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var stored = prefs.getStringSet(CATEGORY_KEY, null)
        if (stored == null) {
            stored = prefs.getStringSet(KEY_CATEGORIES, null)
                ?: defaultAmounts.map { it.toString() }.toSet()
            prefs.edit().putStringSet(CATEGORY_KEY, stored.toSet()).apply()
        }
        val fromPrefs = stored.mapNotNull { it.toIntOrNull() }.filter { it > 0 }.toMutableSet()
        val cardsRoot = File(context.filesDir, StorageConstants.CARDS_ROOT_DIR)
        val simDir = File(cardsRoot, SIM_DIR_NAME)
        if (simDir.isDirectory) {
            simDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".txt")) {
                    val amount = f.name.removeSuffix(".txt").toIntOrNull()
                    if (amount != null && amount > 0) {
                        fromPrefs.add(amount)
                    }
                }
            }
        }
        if (cardsRoot.isDirectory) {
            cardsRoot.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".txt")) {
                    val amount = f.name.removeSuffix(".txt").toIntOrNull()
                    if (amount != null && amount > 0) {
                        fromPrefs.add(amount)
                    }
                }
            }
        }
        return fromPrefs.sorted()
    }

    fun addCategory(context: Context, amount: Int): Boolean = addCategory(context, amount, SimRouting.DEFAULT_SIM)

    fun addCategory(context: Context, amount: Int, sim: Int): Boolean = lock.withLock {
        if (amount <= 0) return false
        val current = categories(context).toMutableSet()
        if (!current.add(amount)) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(CATEGORY_KEY, current.map { it.toString() }.toSet()).apply()
        val f = file(context, amount)
        if (!f.exists()) f.writeText("")
        true
    }

    private fun root(context: Context): File =
        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).apply { mkdirs() }

    private fun simRoot(context: Context): File =
        File(root(context), SIM_DIR_NAME).apply { mkdirs() }

    private fun legacyFile(context: Context, amount: Int): File =
        File(root(context), "$amount.txt")

    private fun file(context: Context, amount: Int, sim: Int = SimRouting.DEFAULT_SIM): File {
        migrateLegacySim1(context, amount)
        return File(simRoot(context), "$amount.txt")
    }

    private fun salesFile(context: Context, sim: Int = SimRouting.DEFAULT_SIM): File {
        migrateLegacySales(context)
        return File(simRoot(context), "sales.csv")
    }

    private fun migrateLegacySim1(context: Context, amount: Int) {
        val target = File(simRoot(context), "$amount.txt")
        val legacy = legacyFile(context, amount)
        if (!target.exists() && legacy.exists()) {
            target.writeText(legacy.readText())
            legacy.delete()
        }
    }

    private fun migrateLegacySales(context: Context) {
        val target = File(simRoot(context), "sales.csv")
        val legacy = File(context.filesDir, "sales.csv")
        if (!target.exists() && legacy.exists()) {
            target.writeText(legacy.readText())
            legacy.delete()
        }
    }

    fun initializeFiles(context: Context) {
        categories(context).forEach { amount ->
            val f = file(context, amount)
            if (!f.exists()) f.writeText("")
        }
        val sf = salesFile(context)
        if (!sf.exists()) sf.writeText("time,amount,phone,card,sim\n")
    }

    /** Durable global allocation ledger. Once a card is allocated to an SMS transaction,
     * it is never automatically returned to stock; this avoids duplicate delivery when
     * Android/carrier send status is ambiguous. */
    private fun allocatedCards(context: Context): Set<String> =
        context.getSharedPreferences(PREF_ALLOCATIONS, Context.MODE_PRIVATE)
            .getStringSet(KEY_ALLOCATED_CARDS, emptySet())?.toSet() ?: emptySet()

    private fun markAllocated(context: Context, card: String): Boolean {
        val prefs = context.getSharedPreferences(PREF_ALLOCATIONS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_ALLOCATED_CARDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (card in current) return false
        current.add(card)
        return prefs.edit().putStringSet(KEY_ALLOCATED_CARDS, current).commit()
    }

    /**
     * Exposes [CardStore]'s exclusive stock lock so cross-engine reservation flows
     * (such as [AutoWalletDb]) can check stock + global allocations and acquire
     * [AutoWalletCardLock] atomically with [takeFirstCard], preserving the strict
     * lock order `AutoWalletGate.lock -> CardStore.lock -> AutoWalletCardLock.lock`.
     */
    internal fun <T> withStockLock(block: () -> T): T = lock.withLock(block)

    /**
     * Checks inside [CardStore.lock] whether [card] is still present in stock for [amount]
     * and has never been allocated or recorded as sold across any subsystem.
     */
    internal fun isCardInStockAndUnallocatedLocked(
        context: Context,
        amount: Int,
        card: String,
        sim: Int = SimRouting.DEFAULT_SIM
    ): Boolean {
        val clean = card.trim()
        if (clean.isBlank()) return false
        if (clean in allocatedCards(context) || sales(context).any { it.card == clean }) return false
        val f = file(context, amount, sim)
        if (!f.exists()) return false
        return f.readLines().any { it.trim() == clean }
    }

    private fun writeFileAtomically(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    /** Checks whether a card was already permanently allocated or sold across any app flow. */
    fun isCardAllocatedOrSold(context: Context, card: String): Boolean = lock.withLock {
        val clean = card.trim()
        if (clean.isBlank()) return true
        clean in allocatedCards(context) || sales(context).any { it.card == clean }
    }

    /**
     * Marks a card as permanently consumed in the global allocation ledger after confirmed delivery,
     * ensuring it can never be re-imported or re-sent by any subsystem.
     */
    fun markCardPermanentlyConsumed(context: Context, card: String): Boolean = lock.withLock {
        val clean = card.trim()
        if (clean.isBlank()) return false
        val prefs = context.getSharedPreferences(PREF_ALLOCATIONS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_ALLOCATED_CARDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (clean in current) return true
        current.add(clean)
        prefs.edit().putStringSet(KEY_ALLOCATED_CARDS, current).commit()
    }

    fun addCards(context: Context, amount: Int, raw: String): Int = addCards(context, amount, raw, 1)

    fun addCards(context: Context, amount: Int, raw: String, sim: Int): Int = lock.withLock {
        initializeFiles(context)
        if (!categories(context, sim).contains(amount)) return 0
        val cards = raw.lines().map { it.trim() }
            .filter { it.isNotEmpty() && it.all(Char::isDigit) }
            .distinct()
        if (cards.isEmpty()) return 0

        // منع تكرار الكرت داخل المخزون أو إدخاله مرة أخرى بعد بيعه.
        val existing = categories(context)
            .flatMap { amountValue -> cards(context, amountValue) }
            .toMutableSet()
        existing += sales(context).map { it.card }
        existing += allocatedCards(context)
        existing += AutoWalletCardLock.allLockedCards(context)
        val uniqueCards = cards.filterNot { existing.contains(it) }
        if (uniqueCards.isEmpty()) return 0

        val f = file(context, amount)
        val old = if (f.exists()) f.readText().trimEnd() else ""
        val block = uniqueCards.joinToString("\n")
        writeFileAtomically(f, if (old.isBlank()) "$block\n" else "$old\n$block\n")
        uniqueCards.size
    }

    fun moveCardsBetween(
        context: Context,
        fromAmount: Int,
        toAmount: Int,
        raw: String,
        fromSim: Int = SimRouting.DEFAULT_SIM,
        toSim: Int = SimRouting.DEFAULT_SIM
    ): Int = moveCards(context, fromAmount, toAmount, raw)

    fun moveCards(context: Context, fromAmount: Int, toAmount: Int, raw: String): Int =
        moveCards(context, fromAmount, toAmount, raw, SimRouting.DEFAULT_SIM)

    fun moveCards(context: Context, fromAmount: Int, toAmount: Int, raw: String, sim: Int): Int = lock.withLock {
        initializeFiles(context)
        if (fromAmount == toAmount) return 0
        if (!categories(context).contains(fromAmount) || !categories(context).contains(toAmount)) return 0

        val requested = raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.all(Char::isDigit) }
        if (requested.isEmpty()) return 0

        val sourceFile = file(context, fromAmount, sim)
        val destinationFile = file(context, toAmount, sim)
        if (!sourceFile.exists()) return 0

        val sourceCards = sourceFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val destinationExisting = if (destinationFile.exists()) {
            destinationFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        } else emptySet()
        val lockedCards = AutoWalletCardLock.allLockedCards(context)
        val movedCards = mutableListOf<String>()

        requested.forEach { card ->
            val index = sourceCards.indexOf(card)
            if (index >= 0 && card !in lockedCards && !destinationExisting.contains(card) && !movedCards.contains(card)) {
                sourceCards.removeAt(index)
                movedCards.add(card)
            }
        }

        if (movedCards.isEmpty()) return 0

        writeFileAtomically(sourceFile, if (sourceCards.isEmpty()) "" else sourceCards.joinToString("\n") + "\n")

        val oldDestination = if (destinationFile.exists()) destinationFile.readText().trimEnd() else ""
        val block = movedCards.joinToString("\n")
        writeFileAtomically(
            destinationFile,
            if (oldDestination.isBlank()) "$block\n" else "$oldDestination\n$block\n"
        )

        movedCards.size
    }

    fun count(context: Context, amount: Int): Int = count(context, amount, 1)

    fun count(context: Context, amount: Int, sim: Int): Int = lock.withLock {
        val f = file(context, amount, sim)
        if (!f.exists()) return 0
        f.readLines().count { it.trim().isNotEmpty() }
    }

    fun cards(context: Context, amount: Int): List<String> = cards(context, amount, 1)

    fun cards(context: Context, amount: Int, sim: Int): List<String> = lock.withLock {
        val f = file(context, amount, sim)
        if (!f.exists()) return emptyList()
        f.readLines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun deleteCard(context: Context, amount: Int, card: String, sim: Int = 1): Boolean = lock.withLock {
        val cleanCard = card.trim()
        if (cleanCard.isBlank()) return false
        val f = file(context, amount, sim)
        if (!f.exists()) return false
        val lines = f.readLines()
        val remaining = lines.filterNot { it.trim() == cleanCard }
        if (remaining.size == lines.size) return false
        writeFileAtomically(
            f,
            if (remaining.none { it.isNotBlank() }) "" else remaining.filter { it.isNotBlank() }.joinToString("\n") + "\n"
        )
        true
    }

    fun deleteCards(context: Context, amount: Int, selectedCards: Collection<String>, sim: Int = 1): Int = lock.withLock {
        val lockedCards = AutoWalletCardLock.allLockedCards(context)
        val selected = selectedCards.map { it.trim() }.filter { it.isNotBlank() && it !in lockedCards }.toSet()
        if (selected.isEmpty()) return 0
        val f = file(context, amount, sim)
        if (!f.exists()) return 0
        val lines = f.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        val remaining = lines.filterNot { selected.contains(it) }
        val deleted = lines.size - remaining.size
        if (deleted > 0) {
            writeFileAtomically(f, if (remaining.isEmpty()) "" else remaining.joinToString("\n") + "\n")
        }
        deleted
    }

    fun removeFirstCards(context: Context, amount: Int, quantity: Int, sim: Int = 1): Int = lock.withLock {
        if (quantity <= 0) return 0
        val f = file(context, amount, sim)
        if (!f.exists()) return 0
        val lockedCards = AutoWalletCardLock.allLockedCards(context)
        val lines = f.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        var removed = 0
        val remaining = mutableListOf<String>()
        for (line in lines) {
            if (removed < quantity && line !in lockedCards) {
                removed++
            } else {
                remaining.add(line)
            }
        }
        if (removed <= 0) return 0
        writeFileAtomically(f, if (remaining.isEmpty()) "" else remaining.joinToString("\n") + "\n")
        removed
    }

    fun totalStock(context: Context): Int = categories(context).sumOf { count(context, it) }

    fun takeFirstCard(context: Context, amount: Int): String? = takeFirstCard(context, amount, 1)

    fun takeFirstCard(context: Context, amount: Int, sim: Int): String? = lock.withLock {
        val f = file(context, amount, sim)
        if (!f.exists()) f.createNewFile()
        val lines = f.readLines().map { it.trim() }
        val globallyBlocked = allocatedCards(context) +
            sales(context).map { it.card } +
            AutoWalletCardLock.allLockedCards(context)
        // Remove duplicate/previously sold numbers from this stock file while searching.
        val seen = mutableSetOf<String>()
        val candidate = lines.firstOrNull { it.isNotEmpty() && it !in globallyBlocked && seen.add(it) } ?: return null
        val remaining = lines.filterNot { it == candidate }
        writeFileAtomically(
            f,
            if (remaining.none { it.isNotEmpty() }) "" else remaining.filter { it.isNotEmpty() }.joinToString("\n") + "\n"
        )
        // Persist reservation before returning the card to the caller (before SMS send).
        if (!markAllocated(context, candidate)) {
            // If persistence fails, fail closed: the card is removed and not returned for sending.
            return null
        }
        candidate
    }

    fun returnCard(context: Context, amount: Int, card: String) = returnCard(context, amount, card, 1)

    fun returnCard(context: Context, amount: Int, card: String, sim: Int) = lock.withLock {
        val cleanCard = card.trim()
        if (cleanCard.isBlank()) return
        // Allocated or sold cards are never automatically restored to inventory.
        if (cleanCard in allocatedCards(context) || sales(context).any { it.card == cleanCard }) return
        val f = file(context, amount, sim)
        val existing = if (f.exists()) f.readLines().map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
        if (existing.contains(cleanCard)) return
        writeFileAtomically(f, cleanCard + "\n" + if (existing.isEmpty()) "" else existing.joinToString("\n") + "\n")
    }

    fun recordSale(context: Context, amount: Int, phone: String, card: String) =
        recordSale(context, amount, phone, card, SimRouting.DEFAULT_SIM)

    fun recordSale(context: Context, amount: Int, phone: String, card: String, sim: Int): Boolean = lock.withLock {
        initializeFiles(context)
        val cleanCard = card.trim()
        if (cleanCard.isBlank()) return false
        if (sales(context).any { it.card == cleanCard }) return false
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        salesFile(context).appendText("$time,$amount,$phone,$cleanCard,${SimRouting.DEFAULT_SIM}\n")
        true
    }

    fun sales(context: Context): List<Sale> = lock.withLock {
        readSales(context)
    }

    fun sales(context: Context, sim: Int): List<Sale> = lock.withLock {
        readSales(context)
    }

    private fun readSales(context: Context): List<Sale> {
        val f = salesFile(context)
        if (!f.exists()) return emptyList()
        return f.readLines().drop(1).mapNotNull { line ->
            val p = line.split(",", limit = 5)
            if (p.size >= 4) Sale(
                p[0],
                p[1].toIntOrNull() ?: return@mapNotNull null,
                p[2],
                p[3],
                SimRouting.DEFAULT_SIM
            ) else null
        }.sortedByDescending { it.time }
    }

    fun salesCount(context: Context): Int = sales(context).size
    fun salesCount(context: Context, sim: Int): Int = sales(context).size

    fun backupFiles(context: Context): List<File> {
        initializeFiles(context)
        return buildList {
            addAll(categories(context).map { file(context, it) })
            add(salesFile(context))
            OperationLog.backupFile(context).takeIf { it.exists() }?.let { add(it) }
        }
    }
}
