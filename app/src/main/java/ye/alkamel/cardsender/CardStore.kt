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

    private fun categoryKey(sim: Int) = "categories_sim" + (if (sim == 2) 2 else 1)

    fun categories(context: Context): List<Int> = categories(context, 1)

    fun categories(context: Context, sim: Int): List<Int> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = categoryKey(sim)
        var stored = prefs.getStringSet(key, null)
        if (stored == null) {
            // Legacy shared categories belong to SIM1. SIM2 starts independently.
            stored = if (sim != 2) prefs.getStringSet(KEY_CATEGORIES, null)
                else null
            if (stored == null) stored = defaultAmounts.map { it.toString() }.toSet()
            prefs.edit().putStringSet(key, stored!!.toSet()).apply()
        }
        val fromPrefs = stored!!.mapNotNull { it.toIntOrNull() }.filter { it > 0 }.toMutableSet()
        val cardsRoot = File(context.filesDir, StorageConstants.CARDS_ROOT_DIR)
        val simDir = File(cardsRoot, if (sim == 2) "sim2" else "sim1")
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
        if (sim != 2 && cardsRoot.isDirectory) {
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

    fun addCategory(context: Context, amount: Int): Boolean = addCategory(context, amount, 1)

    fun addCategory(context: Context, amount: Int, sim: Int): Boolean = lock.withLock {
        if (amount <= 0) return false
        val current = categories(context, sim).toMutableSet()
        if (!current.add(amount)) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(categoryKey(sim), current.map { it.toString() }.toSet()).apply()
        val f = file(context, amount, sim)
        if (!f.exists()) f.writeText("")
        true
    }

    private fun root(context: Context): File =
        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).apply { mkdirs() }

    private fun simRoot(context: Context, sim: Int): File =
        File(root(context), if (sim == 2) "sim2" else "sim1").apply { mkdirs() }

    private fun legacyFile(context: Context, amount: Int): File =
        File(root(context), "$amount.txt")

    private fun file(context: Context, amount: Int, sim: Int = 1): File {
        migrateLegacySim1(context, amount)
        return File(simRoot(context, sim), "$amount.txt")
    }

    private fun salesFile(context: Context, sim: Int = 1): File {
        migrateLegacySales(context)
        return File(simRoot(context, sim), "sales.csv")
    }

    private fun migrateLegacySim1(context: Context, amount: Int) {
        val target = File(simRoot(context, 1), "$amount.txt")
        val legacy = legacyFile(context, amount)
        if (!target.exists() && legacy.exists()) {
            target.writeText(legacy.readText())
            legacy.delete()
        }
    }

    private fun migrateLegacySales(context: Context) {
        val target = File(simRoot(context, 1), "sales.csv")
        val legacy = File(context.filesDir, "sales.csv")
        if (!target.exists() && legacy.exists()) {
            target.writeText(legacy.readText())
            legacy.delete()
        }
    }

    fun initializeFiles(context: Context) {
        for (sim in 1..2) {
            categories(context, sim).forEach { amount ->
                val f = file(context, amount, sim)
                if (!f.exists()) f.writeText("")
            }
            val sf = salesFile(context, sim)
            if (!sf.exists()) sf.writeText("time,amount,phone,card,sim\n")
        }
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
        val existing = (1..2)
            .flatMap { simValue -> categories(context, simValue).flatMap { amountValue -> cards(context, amountValue, simValue) } }
            .toMutableSet()
        existing += sales(context).map { it.card }
        existing += allocatedCards(context)
        existing += AutoWalletCardLock.allLockedCards(context)
        val uniqueCards = cards.filterNot { existing.contains(it) }
        if (uniqueCards.isEmpty()) return 0

        val f = file(context, amount, sim)
        val old = if (f.exists()) f.readText().trimEnd() else ""
        val block = uniqueCards.joinToString("\n")
        f.writeText(if (old.isBlank()) "$block\n" else "$old\n$block\n")
        uniqueCards.size
    }

    fun moveCardsBetween(context: Context, fromAmount: Int, toAmount: Int, raw: String, fromSim: Int, toSim: Int): Int = lock.withLock {
        initializeFiles(context)
        if (fromSim !in 1..2 || toSim !in 1..2 || (fromAmount == toAmount && fromSim == toSim)) return 0
        if (!categories(context, fromSim).contains(fromAmount) || !categories(context, toSim).contains(toAmount)) return 0
        val requested = raw.lines().map { it.trim() }.filter { it.isNotEmpty() && it.all(Char::isDigit) }.distinct()
        if (requested.isEmpty()) return 0
        val src = file(context, fromAmount, fromSim); val dst = file(context, toAmount, toSim)
        if (!src.exists()) return 0
        val oldSrc = src.readText(); val oldDst = if (dst.exists()) dst.readText() else ""
        val source = oldSrc.lines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val destination = oldDst.lines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val lockedCards = AutoWalletCardLock.allLockedCards(context)
        val allDestinationCards = categories(context, toSim).filter { !(fromSim == toSim && it == fromAmount) }.flatMap { cards(context, it, toSim) }.toSet()
        val moved = mutableListOf<String>()
        requested.forEach { card ->
            val ix = source.indexOf(card)
            if (ix >= 0 && card !in lockedCards && card !in allDestinationCards && card !in destination && card !in moved) {
                source.removeAt(ix); destination.add(card); moved.add(card)
            }
        }
        if (moved.isEmpty()) return 0
        try {
            src.writeText(if (source.isEmpty()) "" else source.joinToString("\n") + "\n")
            dst.parentFile?.mkdirs()
            dst.writeText(if (destination.isEmpty()) "" else destination.joinToString("\n") + "\n")
            moved.size
        } catch (e: Exception) {
            runCatching { src.writeText(oldSrc) }
            runCatching { if (oldDst.isEmpty()) dst.delete() else dst.writeText(oldDst) }
            0
        }
    }

    fun moveCards(context: Context, fromAmount: Int, toAmount: Int, raw: String): Int =
        moveCards(context, fromAmount, toAmount, raw, 1)

    fun moveCards(context: Context, fromAmount: Int, toAmount: Int, raw: String, sim: Int): Int = lock.withLock {
        initializeFiles(context)
        if (sim !in 1..2) return 0
        if (fromAmount == toAmount) return 0
        if (!categories(context, sim).contains(fromAmount) || !categories(context, sim).contains(toAmount)) return 0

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

        sourceFile.writeText(if (sourceCards.isEmpty()) "" else sourceCards.joinToString("\n") + "\n")

        val oldDestination = if (destinationFile.exists()) destinationFile.readText().trimEnd() else ""
        val block = movedCards.joinToString("\n")
        destinationFile.writeText(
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
        val index = lines.indexOfFirst { it.trim() == cleanCard }
        if (index < 0) return false
        val remaining = lines.filterIndexed { i, _ -> i != index }
        f.writeText(if (remaining.isEmpty()) "" else remaining.joinToString("\n") + "\n")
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
            f.writeText(if (remaining.isEmpty()) "" else remaining.joinToString("\n") + "\n")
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
        f.writeText(if (remaining.isEmpty()) "" else remaining.joinToString("\n") + "\n")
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
        f.writeText(if (remaining.none { it.isNotEmpty() }) "" else remaining.filter { it.isNotEmpty() }.joinToString("\n") + "\n")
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
        f.writeText(cleanCard + "\n" + if (existing.isEmpty()) "" else existing.joinToString("\n") + "\n")
    }

    fun recordSale(context: Context, amount: Int, phone: String, card: String) = recordSale(context, amount, phone, card, 1)

    fun recordSale(context: Context, amount: Int, phone: String, card: String, sim: Int): Boolean = lock.withLock {
        initializeFiles(context)
        val cleanCard = card.trim()
        if (cleanCard.isBlank()) return false
        // One card number may appear in the ledger only once across both SIMs.
        if (sales(context).any { it.card == cleanCard }) return false
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        salesFile(context, sim).appendText("$time,$amount,$phone,$cleanCard,$sim\n")
        true
    }

    fun sales(context: Context): List<Sale> = lock.withLock {
        (1..2).flatMap { sim -> readSales(context, sim) }
            .sortedByDescending { it.time }
    }

    fun sales(context: Context, sim: Int): List<Sale> = lock.withLock {
        if (sim !in 1..2) emptyList() else readSales(context, sim)
    }

    private fun readSales(context: Context, sim: Int): List<Sale> {
        val f = salesFile(context, sim)
        if (!f.exists()) return emptyList()
        return f.readLines().drop(1).mapNotNull { line ->
            val p = line.split(",", limit = 5)
            if (p.size >= 4) Sale(
                p[0],
                p[1].toIntOrNull() ?: return@mapNotNull null,
                p[2],
                p[3],
                p.getOrNull(4)?.toIntOrNull() ?: sim
            ) else null
        }.sortedByDescending { it.time }
    }

    fun salesCount(context: Context): Int = sales(context).size
    fun salesCount(context: Context, sim: Int): Int = sales(context, sim).size

    fun backupFiles(context: Context): List<File> {
        initializeFiles(context)
        return buildList {
            for (sim in 1..2) {
                addAll(categories(context, sim).map { file(context, it, sim) })
                add(salesFile(context, sim))
            }
            OperationLog.backupFile(context).takeIf { it.exists() }?.let { add(it) }
        }
    }
}
