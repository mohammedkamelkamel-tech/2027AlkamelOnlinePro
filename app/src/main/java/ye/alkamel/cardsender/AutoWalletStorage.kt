package ye.alkamel.cardsender

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AutoWallet(
    val id: Long,
    val name: String,
    val senderAddress: String,
    val normalizedSender: String,
    val sampleMessage: String,
    val enabled: Boolean,
    val createdAt: Long
)

data class WalletSubscriber(
    val id: Long,
    val walletId: Long,
    val extractedName: String,
    val normalizedName: String,
    val phone: String,
    val sourceMessage: String,
    val createdAt: Long
)

enum class WalletOperationStatus(val dbValue: String, val labelAr: String) {
    PENDING("PENDING", "قيد الإرسال"),
    SUCCESS("SUCCESS", "ناجحة"),
    FAILED("FAILED", "فاشلة"),
    NO_CARD_FOUND("NO_CARD_FOUND", "لم يتم العثور على كرت"),
    UNCONFIRMED("UNCONFIRMED", "غير مؤكد");

    companion object {
        fun fromDb(raw: String?): WalletOperationStatus {
            return entries.firstOrNull { it.dbValue.equals(raw, ignoreCase = true) } ?: FAILED
        }
    }
}

data class WalletOperation(
    val id: Long,
    val operationUid: String,
    val transferUid: String,
    val walletId: Long,
    val walletName: String,
    val subscriberName: String,
    val subscriberPhone: String,
    val transferAmount: Double,
    val cardCategory: Int,
    val cardNumber: String,
    val remainingBalance: String,
    val senderAddress: String,
    val rawMessage: String,
    val sim: Int,
    val status: WalletOperationStatus,
    val failureReason: String,
    val timestamp: Long
) {
    fun formattedTime(): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timestamp))
    }
}

sealed class WalletClaimResult {
    data object Claimed : WalletClaimResult()
    data object DuplicateTransfer : WalletClaimResult()
    data object CardAlreadyReserved : WalletClaimResult()
}

/** Shared lock coordinating Auto Wallet SQLite access and backup/restore checkpoints. */
object AutoWalletGate {
    val lock = Any()
}

/**
 * Lightweight synchronized mirror of cards currently reserved (IN_FLIGHT),
 * ambiguously locked after an interrupted send (AMBIGUOUS_LOCKED), or
 * permanently consumed (CONSUMED) by the Auto Wallet engine.
 *
 * Read by CardStore.takeFirstCard() and CardStore.addCards() so legacy flows
 * (Jaib/Jawali/Salfni) can never allocate a card held by AutoWallet and sent
 * cards can never be re-imported.
 *
 * Lock ordering invariant: AutoWalletGate.lock -> CardStore.lock -> AutoWalletCardLock.lock.
 */
object AutoWalletCardLock {
    private const val KEY_LOCKED_CARDS = "locked_cards"
    private val lock = Any()

    fun allLockedCards(context: Context): Set<String> = synchronized(lock) {
        context.applicationContext
            .getSharedPreferences(StorageConstants.PREF_WALLET_CARD_LOCKS, Context.MODE_PRIVATE)
            .getStringSet(KEY_LOCKED_CARDS, emptySet())
            ?.toSet()
            ?: emptySet()
    }

    fun lockCard(context: Context, cardNumber: String) = synchronized(lock) {
        val clean = cardNumber.trim()
        if (clean.isEmpty()) return
        val prefs = context.applicationContext
            .getSharedPreferences(StorageConstants.PREF_WALLET_CARD_LOCKS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_LOCKED_CARDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (current.add(clean)) {
            prefs.edit().putStringSet(KEY_LOCKED_CARDS, current).commit()
        }
    }

    fun unlockCard(context: Context, cardNumber: String) = synchronized(lock) {
        val clean = cardNumber.trim()
        if (clean.isEmpty()) return
        val prefs = context.applicationContext
            .getSharedPreferences(StorageConstants.PREF_WALLET_CARD_LOCKS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_LOCKED_CARDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (current.remove(clean)) {
            prefs.edit().putStringSet(KEY_LOCKED_CARDS, current).commit()
        }
    }

    fun syncFromDb(context: Context, lockedCards: Set<String>) = synchronized(lock) {
        val cleanSet = lockedCards.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        context.applicationContext
            .getSharedPreferences(StorageConstants.PREF_WALLET_CARD_LOCKS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_LOCKED_CARDS, cleanSet)
            .commit()
    }
}

/**
 * Local SQLite storage for «إدارة المحافظ والتحويلات التلقائية».
 * Stores wallets, subscribers, operations audit log, persistent transfer deduplication,
 * and atomic per-card reservation state completely isolated from other app databases.
 */
class AutoWalletDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    StorageConstants.AUTO_WALLET_DB_NAME,
    null,
    DB_VERSION
) {
    private val appContext = context.applicationContext

    companion object {
        private const val DB_VERSION = 2

        private const val TABLE_WALLETS = "wallets"
        private const val TABLE_SUBSCRIBERS = "wallet_subscribers"
        private const val TABLE_OPERATIONS = "wallet_operations"
        private const val TABLE_PROCESSED = "wallet_processed_transfers"
        private const val TABLE_RESERVATIONS = "wallet_card_reservations"

        const val RESERVATION_IN_FLIGHT = "IN_FLIGHT"
        const val RESERVATION_CONSUMED = "CONSUMED"
        const val RESERVATION_AMBIGUOUS_LOCKED = "AMBIGUOUS_LOCKED"

        const val REASON_INTERRUPTED_SEND =
            "توقف التطبيق قبل تأكيد إرسال SMS؛ بقي الكرت في المخزون ومُنع إعادة إرسال الحوالة أو الكرت تلقائياً"
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_WALLETS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                sender_address TEXT NOT NULL,
                normalized_sender TEXT NOT NULL UNIQUE,
                sample_message TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SUBSCRIBERS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                wallet_id INTEGER NOT NULL,
                extracted_name TEXT NOT NULL,
                normalized_name TEXT NOT NULL,
                phone TEXT NOT NULL,
                source_message TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                UNIQUE(wallet_id, normalized_name),
                FOREIGN KEY(wallet_id) REFERENCES $TABLE_WALLETS(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_OPERATIONS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                operation_uid TEXT NOT NULL UNIQUE,
                transfer_uid TEXT NOT NULL,
                wallet_id INTEGER NOT NULL,
                wallet_name TEXT NOT NULL,
                subscriber_name TEXT NOT NULL,
                subscriber_phone TEXT NOT NULL,
                transfer_amount REAL NOT NULL,
                card_category INTEGER NOT NULL,
                card_number TEXT NOT NULL DEFAULT '',
                remaining_balance TEXT NOT NULL DEFAULT '',
                sender_address TEXT NOT NULL DEFAULT '',
                raw_message TEXT NOT NULL DEFAULT '',
                sim INTEGER NOT NULL DEFAULT 1,
                status TEXT NOT NULL,
                failure_reason TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PROCESSED (
                transfer_uid TEXT PRIMARY KEY,
                wallet_id INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_RESERVATIONS (
                card_number TEXT PRIMARY KEY,
                operation_uid TEXT NOT NULL UNIQUE,
                transfer_uid TEXT NOT NULL,
                sim INTEGER NOT NULL,
                card_category INTEGER NOT NULL,
                state TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wallet_subs_wallet ON $TABLE_SUBSCRIBERS(wallet_id, normalized_name)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wallet_ops_time ON $TABLE_OPERATIONS(timestamp DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wallet_ops_wallet ON $TABLE_OPERATIONS(wallet_id, timestamp DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wallet_ops_status ON $TABLE_OPERATIONS(status)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_wallet_ops_transfer_uid ON $TABLE_OPERATIONS(transfer_uid)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_wallet_res_state ON $TABLE_RESERVATIONS(state)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
        if (oldVersion < 2) {
            // Backfill reservation table for any existing v1 rows that held a card.
            db.execSQL(
                """
                INSERT OR IGNORE INTO $TABLE_RESERVATIONS
                    (card_number, operation_uid, transfer_uid, sim, card_category, state, created_at)
                SELECT
                    TRIM(card_number),
                    operation_uid,
                    transfer_uid,
                    sim,
                    card_category,
                    CASE status
                        WHEN 'SUCCESS' THEN '$RESERVATION_CONSUMED'
                        WHEN 'PENDING' THEN '$RESERVATION_IN_FLIGHT'
                        ELSE '$RESERVATION_AMBIGUOUS_LOCKED'
                    END,
                    timestamp
                FROM $TABLE_OPERATIONS
                WHERE TRIM(card_number) != '' AND status IN ('PENDING', 'SUCCESS', 'UNCONFIRMED')
                """.trimIndent()
            )
        }
    }

    // ---- Wallets CRUD ----

    fun getAllWallets(): List<AutoWallet> = synchronized(AutoWalletGate.lock) {
        val list = mutableListOf<AutoWallet>()
        readableDatabase.rawQuery(
            "SELECT id, name, sender_address, normalized_sender, sample_message, enabled, created_at " +
                "FROM $TABLE_WALLETS ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    AutoWallet(
                        id = c.getLong(0),
                        name = c.getString(1),
                        senderAddress = c.getString(2),
                        normalizedSender = c.getString(3),
                        sampleMessage = c.getString(4),
                        enabled = c.getInt(5) != 0,
                        createdAt = c.getLong(6)
                    )
                )
            }
        }
        list
    }

    fun getWallet(walletId: Long): AutoWallet? = synchronized(AutoWalletGate.lock) {
        readableDatabase.rawQuery(
            "SELECT id, name, sender_address, normalized_sender, sample_message, enabled, created_at " +
                "FROM $TABLE_WALLETS WHERE id = ?",
            arrayOf(walletId.toString())
        ).use { c ->
            if (!c.moveToFirst()) null
            else AutoWallet(
                id = c.getLong(0),
                name = c.getString(1),
                senderAddress = c.getString(2),
                normalizedSender = c.getString(3),
                sampleMessage = c.getString(4),
                enabled = c.getInt(5) != 0,
                createdAt = c.getLong(6)
            )
        }
    }

    fun findWalletBySender(originating: String, displayOriginating: String = ""): AutoWallet? =
        synchronized(AutoWalletGate.lock) {
            val candidates = listOf(originating, displayOriginating)
                .map { WalletMessageParser.normalizeSenderAddress(it) }
                .filter { it.isNotBlank() }
                .distinct()
            if (candidates.isEmpty()) return@synchronized null
            val wallets = getAllWallets()
            wallets.firstOrNull { wallet ->
                candidates.any { candidate -> wallet.normalizedSender == candidate }
            }
        }

    fun insertWallet(name: String, senderAddress: String, sampleMessage: String, enabled: Boolean = true): Long =
        synchronized(AutoWalletGate.lock) {
            val normalizedSender = WalletMessageParser.normalizeSenderAddress(senderAddress)
            require(name.isNotBlank()) { "اسم المحفظة مطلوب" }
            require(normalizedSender.isNotBlank()) { "رقم أو معرّف المرسل مطلوب" }
            val values = ContentValues().apply {
                put("name", name.trim())
                put("sender_address", senderAddress.trim())
                put("normalized_sender", normalizedSender)
                put("sample_message", sampleMessage.trim())
                put("enabled", if (enabled) 1 else 0)
                put("created_at", System.currentTimeMillis())
            }
            writableDatabase.insertOrThrow(TABLE_WALLETS, null, values)
        }

    fun updateWallet(walletId: Long, name: String, senderAddress: String, sampleMessage: String, enabled: Boolean): Boolean =
        synchronized(AutoWalletGate.lock) {
            val normalizedSender = WalletMessageParser.normalizeSenderAddress(senderAddress)
            require(name.isNotBlank()) { "اسم المحفظة مطلوب" }
            require(normalizedSender.isNotBlank()) { "رقم أو معرّف المرسل مطلوب" }
            val values = ContentValues().apply {
                put("name", name.trim())
                put("sender_address", senderAddress.trim())
                put("normalized_sender", normalizedSender)
                put("sample_message", sampleMessage.trim())
                put("enabled", if (enabled) 1 else 0)
            }
            writableDatabase.update(TABLE_WALLETS, values, "id = ?", arrayOf(walletId.toString())) > 0
        }

    fun setWalletEnabled(walletId: Long, enabled: Boolean): Boolean = synchronized(AutoWalletGate.lock) {
        val values = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        writableDatabase.update(TABLE_WALLETS, values, "id = ?", arrayOf(walletId.toString())) > 0
    }

    fun deleteWallet(walletId: Long): Boolean = synchronized(AutoWalletGate.lock) {
        writableDatabase.delete(TABLE_WALLETS, "id = ?", arrayOf(walletId.toString())) > 0
    }

    fun hasSenderConflict(senderAddress: String, excludeWalletId: Long? = null): Boolean =
        synchronized(AutoWalletGate.lock) {
            val normalized = WalletMessageParser.normalizeSenderAddress(senderAddress)
            if (normalized.isBlank()) return@synchronized false
            val sql = if (excludeWalletId != null) {
                "SELECT 1 FROM $TABLE_WALLETS WHERE normalized_sender = ? AND id != ? LIMIT 1"
            } else {
                "SELECT 1 FROM $TABLE_WALLETS WHERE normalized_sender = ? LIMIT 1"
            }
            val args = if (excludeWalletId != null) {
                arrayOf(normalized, excludeWalletId.toString())
            } else {
                arrayOf(normalized)
            }
            readableDatabase.rawQuery(sql, args).use { it.moveToFirst() }
        }

    // ---- Subscribers CRUD ----

    fun getSubscribers(walletId: Long): List<WalletSubscriber> = synchronized(AutoWalletGate.lock) {
        val list = mutableListOf<WalletSubscriber>()
        readableDatabase.rawQuery(
            "SELECT id, wallet_id, extracted_name, normalized_name, phone, source_message, created_at " +
                "FROM $TABLE_SUBSCRIBERS WHERE wallet_id = ? ORDER BY id DESC",
            arrayOf(walletId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    WalletSubscriber(
                        id = c.getLong(0),
                        walletId = c.getLong(1),
                        extractedName = c.getString(2),
                        normalizedName = c.getString(3),
                        phone = c.getString(4),
                        sourceMessage = c.getString(5),
                        createdAt = c.getLong(6)
                    )
                )
            }
        }
        list
    }

    fun getTotalSubscribersCount(): Int = synchronized(AutoWalletGate.lock) {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_SUBSCRIBERS", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getSubscriberCountsByWallet(): Map<Long, Int> = synchronized(AutoWalletGate.lock) {
        val map = mutableMapOf<Long, Int>()
        readableDatabase.rawQuery(
            "SELECT wallet_id, COUNT(*) FROM $TABLE_SUBSCRIBERS GROUP BY wallet_id",
            null
        ).use { c ->
            while (c.moveToNext()) {
                map[c.getLong(0)] = c.getInt(1)
            }
        }
        map
    }

    fun getSubscriberNamesByPhone(): Map<String, String> = synchronized(AutoWalletGate.lock) {
        val map = mutableMapOf<String, String>()
        readableDatabase.rawQuery(
            "SELECT phone, extracted_name FROM $TABLE_SUBSCRIBERS ORDER BY id DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val normalized = LoanManager.normalizePhone(c.getString(0).orEmpty())
                val name = c.getString(1).orEmpty().trim()
                if (normalized.isNotBlank() && name.isNotBlank() && !map.containsKey(normalized)) {
                    map[normalized] = name
                }
            }
        }
        map
    }

    fun findSubscriberByName(walletId: Long, normalizedName: String): WalletSubscriber? =
        synchronized(AutoWalletGate.lock) {
            if (normalizedName.isBlank()) return@synchronized null
            readableDatabase.rawQuery(
                "SELECT id, wallet_id, extracted_name, normalized_name, phone, source_message, created_at " +
                    "FROM $TABLE_SUBSCRIBERS WHERE wallet_id = ? AND normalized_name = ? LIMIT 1",
                arrayOf(walletId.toString(), normalizedName)
            ).use { c ->
                if (!c.moveToFirst()) null
                else WalletSubscriber(
                    id = c.getLong(0),
                    walletId = c.getLong(1),
                    extractedName = c.getString(2),
                    normalizedName = c.getString(3),
                    phone = c.getString(4),
                    sourceMessage = c.getString(5),
                    createdAt = c.getLong(6)
                )
            }
        }

    fun hasSubscriberNameConflict(walletId: Long, normalizedName: String, excludeSubscriberId: Long? = null): Boolean =
        synchronized(AutoWalletGate.lock) {
            if (normalizedName.isBlank()) return@synchronized false
            val sql = if (excludeSubscriberId != null) {
                "SELECT 1 FROM $TABLE_SUBSCRIBERS WHERE wallet_id = ? AND normalized_name = ? AND id != ? LIMIT 1"
            } else {
                "SELECT 1 FROM $TABLE_SUBSCRIBERS WHERE wallet_id = ? AND normalized_name = ? LIMIT 1"
            }
            val args = if (excludeSubscriberId != null) {
                arrayOf(walletId.toString(), normalizedName, excludeSubscriberId.toString())
            } else {
                arrayOf(walletId.toString(), normalizedName)
            }
            readableDatabase.rawQuery(sql, args).use { it.moveToFirst() }
        }

    fun insertSubscriber(
        walletId: Long,
        extractedName: String,
        phone: String,
        sourceMessage: String
    ): Long = synchronized(AutoWalletGate.lock) {
        val cleanName = WalletMessageParser.cleanDisplayName(extractedName)
        val normName = WalletMessageParser.normalizeArabicName(cleanName)
        val cleanPhone = WalletMessageParser.normalizePhone(phone)
        require(normName.isNotBlank()) { "تعذر استخراج اسم المشترك" }
        require(cleanPhone.length >= 7) { "رقم جوال المشترك غير صالح" }
        val values = ContentValues().apply {
            put("wallet_id", walletId)
            put("extracted_name", cleanName)
            put("normalized_name", normName)
            put("phone", cleanPhone)
            put("source_message", sourceMessage.trim())
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertOrThrow(TABLE_SUBSCRIBERS, null, values)
    }

    fun updateSubscriber(
        subscriberId: Long,
        extractedName: String,
        phone: String,
        sourceMessage: String
    ): Boolean = synchronized(AutoWalletGate.lock) {
        val cleanName = WalletMessageParser.cleanDisplayName(extractedName)
        val normName = WalletMessageParser.normalizeArabicName(cleanName)
        val cleanPhone = WalletMessageParser.normalizePhone(phone)
        require(normName.isNotBlank()) { "تعذر استخراج اسم المشترك" }
        require(cleanPhone.length >= 7) { "رقم جوال المشترك غير صالح" }
        val values = ContentValues().apply {
            put("extracted_name", cleanName)
            put("normalized_name", normName)
            put("phone", cleanPhone)
            put("source_message", sourceMessage.trim())
        }
        writableDatabase.update(TABLE_SUBSCRIBERS, values, "id = ?", arrayOf(subscriberId.toString())) > 0
    }

    fun deleteSubscriber(subscriberId: Long): Boolean = synchronized(AutoWalletGate.lock) {
        writableDatabase.delete(TABLE_SUBSCRIBERS, "id = ?", arrayOf(subscriberId.toString())) > 0
    }

    // ---- Deduplication & Atomic Card Reservations ----

    fun isTransferProcessed(transferUid: String): Boolean = synchronized(AutoWalletGate.lock) {
        readableDatabase.rawQuery(
            "SELECT 1 FROM $TABLE_PROCESSED WHERE transfer_uid = ? LIMIT 1",
            arrayOf(transferUid)
        ).use { it.moveToFirst() }
    }

    fun getAllLockedCardNumbers(): Set<String> = synchronized(AutoWalletGate.lock) {
        val set = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT card_number FROM $TABLE_RESERVATIONS", null).use { c ->
            while (c.moveToNext()) {
                val card = c.getString(0)?.trim().orEmpty()
                if (card.isNotEmpty()) set.add(card)
            }
        }
        set
    }

    fun getCardReservationState(cardNumber: String): String? = synchronized(AutoWalletGate.lock) {
        val clean = cardNumber.trim()
        if (clean.isEmpty()) return@synchronized null
        readableDatabase.rawQuery(
            "SELECT state FROM $TABLE_RESERVATIONS WHERE card_number = ? LIMIT 1",
            arrayOf(clean)
        ).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    /**
     * Atomically performs all three pre-send commitments in ONE SQLite transaction:
     * 1. Claims [transferUid] in `wallet_processed_transfers` (prevents duplicate send).
     * 2. Reserves [op.cardNumber] as IN_FLIGHT in `wallet_card_reservations` (prevents two
     *    transfers from ever picking the same card, while keeping the card in CardStore).
     * 3. Inserts the PENDING operation audit record into `wallet_operations`.
     *
     * If the card is already reserved, the entire transaction rolls back so the caller
     * can safely try the next available card without burning the transfer UID.
     */
    fun claimAndPreparePendingOperation(
        walletId: Long,
        transferUid: String,
        op: WalletOperation
    ): WalletClaimResult = synchronized(AutoWalletGate.lock) {
        val cleanCard = op.cardNumber.trim()
        require(cleanCard.isNotEmpty()) { "Card number is required for a pending wallet send" }

        CardStore.withStockLock {
            // Re-verify inside CardStore.lock that no concurrent legacy/delayed/loan/reward/contest
            // flow popped or allocated this card between candidate listing and reservation.
            if (!CardStore.isCardInStockAndUnallocatedLocked(appContext, op.cardCategory, cleanCard, op.sim)) {
                return@withStockLock WalletClaimResult.CardAlreadyReserved
            }

            val db = writableDatabase
            val now = System.currentTimeMillis()
            var committed = false

            db.beginTransaction()
            try {
                val processedValues = ContentValues().apply {
                    put("transfer_uid", transferUid)
                    put("wallet_id", walletId)
                    put("created_at", now)
                }
                val processedRow = db.insertWithOnConflict(
                    TABLE_PROCESSED,
                    null,
                    processedValues,
                    SQLiteDatabase.CONFLICT_IGNORE
                )
                if (processedRow == -1L) {
                    return@withStockLock WalletClaimResult.DuplicateTransfer
                }

                val reservationValues = ContentValues().apply {
                    put("card_number", cleanCard)
                    put("operation_uid", op.operationUid)
                    put("transfer_uid", transferUid)
                    put("sim", op.sim)
                    put("card_category", op.cardCategory)
                    put("state", RESERVATION_IN_FLIGHT)
                    put("created_at", now)
                }
                val reservationRow = db.insertWithOnConflict(
                    TABLE_RESERVATIONS,
                    null,
                    reservationValues,
                    SQLiteDatabase.CONFLICT_IGNORE
                )
                if (reservationRow == -1L) {
                    // Transaction will roll back, releasing the transfer_uid claim so the caller
                    // can retry with another unreserved card from CardStore.
                    return@withStockLock WalletClaimResult.CardAlreadyReserved
                }

                db.insertOrThrow(TABLE_OPERATIONS, null, operationContentValues(op.copy(cardNumber = cleanCard)))
                db.setTransactionSuccessful()
                committed = true
            } finally {
                db.endTransaction()
            }

            if (committed) {
                // Lock while still inside CardStore.lock so CardStore.takeFirstCard() is guaranteed
                // to observe this reservation before it can read stock.
                AutoWalletCardLock.lockCard(appContext, cleanCard)
                WalletClaimResult.Claimed
            } else {
                WalletClaimResult.DuplicateTransfer
            }
        }
    }

    /**
     * Atomically claims [transferUid] and records a non-sending terminal operation
     * (unregistered subscriber, invalid/missing denomination, out-of-stock, missing SEND_SMS permission)
     * in ONE SQLite transaction without reserving or deleting any card.
     */
    fun claimAndRecordNonSendingOperation(
        walletId: Long,
        transferUid: String,
        op: WalletOperation
    ): Boolean = synchronized(AutoWalletGate.lock) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            val processedValues = ContentValues().apply {
                put("transfer_uid", transferUid)
                put("wallet_id", walletId)
                put("created_at", now)
            }
            val processedRow = db.insertWithOnConflict(
                TABLE_PROCESSED,
                null,
                processedValues,
                SQLiteDatabase.CONFLICT_IGNORE
            )
            if (processedRow == -1L) {
                return@synchronized false
            }
            db.insertOrThrow(TABLE_OPERATIONS, null, operationContentValues(op))
            db.setTransactionSuccessful()
            true
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Atomically finalizes a confirmed SMS delivery (PENDING or UNCONFIRMED -> SUCCESS)
     * and permanently marks the card reservation as CONSUMED so it can never be reused.
     */
    fun finalizeOperationSuccess(operationUid: String): Boolean = synchronized(AutoWalletGate.lock) {
        val db = writableDatabase
        var consumedCard = ""
        var updated = false

        db.beginTransaction()
        try {
            val op = getOperationByUidLocked(db, operationUid) ?: return@synchronized false
            if (op.status != WalletOperationStatus.PENDING && op.status != WalletOperationStatus.UNCONFIRMED) {
                return@synchronized false
            }

            val opValues = ContentValues().apply {
                put("status", WalletOperationStatus.SUCCESS.dbValue)
                put("failure_reason", "")
            }
            val rows = db.update(
                TABLE_OPERATIONS,
                opValues,
                "operation_uid = ? AND status IN (?, ?)",
                arrayOf(
                    operationUid,
                    WalletOperationStatus.PENDING.dbValue,
                    WalletOperationStatus.UNCONFIRMED.dbValue
                )
            )
            if (rows <= 0) return@synchronized false

            consumedCard = op.cardNumber.trim()
            if (consumedCard.isNotEmpty()) {
                val resValues = ContentValues().apply {
                    put("card_number", consumedCard)
                    put("operation_uid", op.operationUid)
                    put("transfer_uid", op.transferUid)
                    put("sim", op.sim)
                    put("card_category", op.cardCategory)
                    put("state", RESERVATION_CONSUMED)
                    put("created_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict(
                    TABLE_RESERVATIONS,
                    null,
                    resValues,
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }

            db.setTransactionSuccessful()
            updated = true
        } finally {
            db.endTransaction()
        }

        if (updated && consumedCard.isNotEmpty()) {
            AutoWalletCardLock.lockCard(appContext, consumedCard)
        }
        updated
    }

    /**
     * Atomically finalizes a failed SMS send (PENDING or UNCONFIRMED -> FAILED).
     * - When [releaseCardLock] is true (definite send failure before any SMS part succeeded),
     *   deletes the IN_FLIGHT card reservation so the untouched card in CardStore can be used cleanly.
     * - When [releaseCardLock] is false (partial multipart delivery or ambiguous error),
     *   keeps the card locked as AMBIGUOUS_LOCKED while leaving it intact in CardStore.
     */
    fun finalizeOperationFailure(
        operationUid: String,
        failureReason: String,
        releaseCardLock: Boolean
    ): Boolean = synchronized(AutoWalletGate.lock) {
        val db = writableDatabase
        var cardNumber = ""
        var lockReleased = false
        var updated = false

        db.beginTransaction()
        try {
            val op = getOperationByUidLocked(db, operationUid) ?: return@synchronized false
            if (op.status != WalletOperationStatus.PENDING && op.status != WalletOperationStatus.UNCONFIRMED) {
                return@synchronized false
            }

            val opValues = ContentValues().apply {
                put("status", WalletOperationStatus.FAILED.dbValue)
                put("failure_reason", failureReason)
            }
            val rows = db.update(
                TABLE_OPERATIONS,
                opValues,
                "operation_uid = ? AND status IN (?, ?)",
                arrayOf(
                    operationUid,
                    WalletOperationStatus.PENDING.dbValue,
                    WalletOperationStatus.UNCONFIRMED.dbValue
                )
            )
            if (rows <= 0) return@synchronized false

            cardNumber = op.cardNumber.trim()
            if (cardNumber.isNotEmpty()) {
                if (releaseCardLock) {
                    val deleted = db.delete(
                        TABLE_RESERVATIONS,
                        "operation_uid = ? AND state = ?",
                        arrayOf(operationUid, RESERVATION_IN_FLIGHT)
                    )
                    lockReleased = deleted > 0
                } else {
                    val resValues = ContentValues().apply {
                        put("state", RESERVATION_AMBIGUOUS_LOCKED)
                    }
                    db.update(
                        TABLE_RESERVATIONS,
                        resValues,
                        "operation_uid = ? AND state != ?",
                        arrayOf(operationUid, RESERVATION_CONSUMED)
                    )
                }
            }

            db.setTransactionSuccessful()
            updated = true
        } finally {
            db.endTransaction()
        }

        if (updated && cardNumber.isNotEmpty()) {
            if (releaseCardLock && lockReleased) {
                AutoWalletCardLock.unlockCard(appContext, cardNumber)
            } else {
                AutoWalletCardLock.lockCard(appContext, cardNumber)
            }
        }
        updated
    }

    /** Updates progress/retry reason on an active PENDING operation without unlocking its card. */
    fun updatePendingRetryNote(operationUid: String, note: String): Boolean = synchronized(AutoWalletGate.lock) {
        val values = ContentValues().apply {
            put("failure_reason", note)
        }
        writableDatabase.update(
            TABLE_OPERATIONS,
            values,
            "operation_uid = ? AND status = ?",
            arrayOf(operationUid, WalletOperationStatus.PENDING.dbValue)
        ) > 0
    }

    /**
     * Atomically transitions a FAILED, UNCONFIRMED, or NO_CARD_FOUND wallet operation back to PENDING
     * for instant manual resend while preserving its existing allocated card (or locking a newly chosen
     * card when none was previously allocated).
     */
    fun prepareOperationForManualResend(
        operationUid: String,
        assignedCard: String? = null,
        resolvedSim: Int? = null
    ): Boolean = synchronized(AutoWalletGate.lock) {
        CardStore.withStockLock {
            val db = writableDatabase
            var lockedCard = ""
            var updated = false

            db.beginTransaction()
            try {
                val op = getOperationByUidLocked(db, operationUid) ?: return@withStockLock false
                if (op.status == WalletOperationStatus.SUCCESS || op.status == WalletOperationStatus.PENDING) {
                    return@withStockLock false
                }
                val isNewlyAssignedCard = op.cardNumber.trim().isBlank()
                val effectiveCard = op.cardNumber.trim().ifBlank { assignedCard?.trim().orEmpty() }
                if (effectiveCard.isEmpty()) return@withStockLock false
                val effectiveSim = resolvedSim?.let { SimRouting.normalizeSim(it) } ?: op.sim

                // Never allow a newly chosen or previously released card that has already been
                // allocated/sold by another subsystem to be re-sent.
                if (isNewlyAssignedCard) {
                    if (!CardStore.isCardInStockAndUnallocatedLocked(appContext, op.cardCategory, effectiveCard, effectiveSim)) {
                        return@withStockLock false
                    }
                } else if (CardStore.isCardAllocatedOrSold(appContext, effectiveCard)) {
                    return@withStockLock false
                }

                // Ensure this card is not reserved by a DIFFERENT operation.
                db.rawQuery(
                    "SELECT operation_uid, state FROM $TABLE_RESERVATIONS WHERE card_number = ? LIMIT 1",
                    arrayOf(effectiveCard)
                ).use { c ->
                    if (c.moveToFirst()) {
                        val ownerUid = c.getString(0)
                        val state = c.getString(1)
                        if (ownerUid != operationUid || state == RESERVATION_CONSUMED) {
                            return@withStockLock false
                        }
                    }
                }

                val resValues = ContentValues().apply {
                    put("card_number", effectiveCard)
                    put("operation_uid", op.operationUid)
                    put("transfer_uid", op.transferUid)
                    put("sim", effectiveSim)
                    put("card_category", op.cardCategory)
                    put("state", RESERVATION_IN_FLIGHT)
                    put("created_at", System.currentTimeMillis())
                }
                db.insertWithOnConflict(
                    TABLE_RESERVATIONS,
                    null,
                    resValues,
                    SQLiteDatabase.CONFLICT_REPLACE
                )

                val opValues = ContentValues().apply {
                    put("status", WalletOperationStatus.PENDING.dbValue)
                    put("card_number", effectiveCard)
                    put("sim", effectiveSim)
                    put("failure_reason", "جاري إعادة إرسال الكرت يدوياً عبر ${SimRouting.label(effectiveSim)}...")
                }
                val rows = db.update(
                    TABLE_OPERATIONS,
                    opValues,
                    "operation_uid = ? AND status IN (?, ?, ?)",
                    arrayOf(
                        operationUid,
                        WalletOperationStatus.FAILED.dbValue,
                        WalletOperationStatus.UNCONFIRMED.dbValue,
                        WalletOperationStatus.NO_CARD_FOUND.dbValue
                    )
                )
                if (rows <= 0) return@withStockLock false

                lockedCard = effectiveCard
                db.setTransactionSuccessful()
                updated = true
            } finally {
                db.endTransaction()
            }

            if (updated && lockedCard.isNotEmpty()) {
                AutoWalletCardLock.lockCard(appContext, lockedCard)
            }
            updated
        }
    }

    /**
     * Reconciles PENDING operations whose SMS confirmation callback never arrived
     * (e.g., process killed or device rebooted mid-send):
     * - Marks operation UNCONFIRMED (transfer_uid stays claimed -> NEVER resends).
     * - Keeps card intact inside CardStore (NEVER deleted without RESULT_OK).
     * - Transitions card reservation IN_FLIGHT -> AMBIGUOUS_LOCKED so no other transfer
     *   or legacy flow can accidentally send the same card.
     */
    fun reconcileInterruptedOperations(staleBeforeMillis: Long): Int = synchronized(AutoWalletGate.lock) {
        val db = writableDatabase
        val staleUids = mutableListOf<String>()

        db.beginTransaction()
        try {
            db.rawQuery(
                """
                SELECT o.operation_uid
                FROM $TABLE_OPERATIONS o
                LEFT JOIN $TABLE_RESERVATIONS r ON r.operation_uid = o.operation_uid
                WHERE o.status = ?
                  AND COALESCE(r.created_at, o.timestamp) <= ?
                """.trimIndent(),
                arrayOf(WalletOperationStatus.PENDING.dbValue, staleBeforeMillis.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    staleUids.add(c.getString(0))
                }
            }

            if (staleUids.isNotEmpty()) {
                val opValues = ContentValues().apply {
                    put("status", WalletOperationStatus.UNCONFIRMED.dbValue)
                    put("failure_reason", REASON_INTERRUPTED_SEND)
                }
                val resValues = ContentValues().apply {
                    put("state", RESERVATION_AMBIGUOUS_LOCKED)
                }
                staleUids.forEach { opUid ->
                    db.update(
                        TABLE_OPERATIONS,
                        opValues,
                        "operation_uid = ? AND status = ?",
                        arrayOf(opUid, WalletOperationStatus.PENDING.dbValue)
                    )
                    db.update(
                        TABLE_RESERVATIONS,
                        resValues,
                        "operation_uid = ? AND state = ?",
                        arrayOf(opUid, RESERVATION_IN_FLIGHT)
                    )
                }
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        // Always keep AutoWalletCardLock synchronized with authoritative SQLite reservations.
        AutoWalletCardLock.syncFromDb(appContext, getAllLockedCardNumbers())
        staleUids.size
    }

    // ---- Operations Audit Log Queries ----

    fun getOperationByUid(operationUid: String): WalletOperation? = synchronized(AutoWalletGate.lock) {
        getOperationByUidLocked(readableDatabase, operationUid)
    }

    private fun getOperationByUidLocked(db: SQLiteDatabase, operationUid: String): WalletOperation? {
        return db.rawQuery(
            "SELECT id, operation_uid, transfer_uid, wallet_id, wallet_name, subscriber_name, " +
                "subscriber_phone, transfer_amount, card_category, card_number, remaining_balance, " +
                "sender_address, raw_message, sim, status, failure_reason, timestamp " +
                "FROM $TABLE_OPERATIONS WHERE operation_uid = ? LIMIT 1",
            arrayOf(operationUid)
        ).use { c ->
            if (!c.moveToFirst()) null else readOperationCursor(c)
        }
    }

    fun getOperations(
        walletId: Long? = null,
        status: WalletOperationStatus? = null,
        limit: Int = 500
    ): List<WalletOperation> = synchronized(AutoWalletGate.lock) {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (walletId != null) {
            where.add("wallet_id = ?")
            args.add(walletId.toString())
        }
        if (status != null) {
            where.add("status = ?")
            args.add(status.dbValue)
        }
        val whereClause = if (where.isEmpty()) "" else "WHERE ${where.joinToString(" AND ")}"
        val list = mutableListOf<WalletOperation>()
        readableDatabase.rawQuery(
            "SELECT id, operation_uid, transfer_uid, wallet_id, wallet_name, subscriber_name, " +
                "subscriber_phone, transfer_amount, card_category, card_number, remaining_balance, " +
                "sender_address, raw_message, sim, status, failure_reason, timestamp " +
                "FROM $TABLE_OPERATIONS $whereClause ORDER BY timestamp DESC, id DESC LIMIT $limit",
            args.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                list.add(readOperationCursor(c))
            }
        }
        list
    }

    /**
     * Returns the latest non-blank extracted remaining balance per wallet (parsed to Double),
     * ordered by most recent operation timestamp. Never modifies state.
     */
    fun getLatestBalancesByWallet(): Map<Long, Double> = synchronized(AutoWalletGate.lock) {
        val result = mutableMapOf<Long, Double>()
        readableDatabase.rawQuery(
            "SELECT wallet_id, remaining_balance FROM $TABLE_OPERATIONS " +
                "WHERE TRIM(remaining_balance) != '' ORDER BY timestamp DESC, id DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val walletId = c.getLong(0)
                if (result.containsKey(walletId)) continue
                val raw = c.getString(1) ?: continue
                val cleaned = WalletMessageParser.normalizeDigits(raw)
                    .replace(",", "")
                    .replace(" ", "")
                val parsed = cleaned.toDoubleOrNull()
                if (parsed != null && parsed >= 0.0) {
                    result[walletId] = parsed
                }
            }
        }
        result
    }

    fun checkpointForBackup() = synchronized(AutoWalletGate.lock) {
        writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use {
            while (it.moveToNext()) { /* drain */ }
        }
    }

    private fun operationContentValues(op: WalletOperation): ContentValues = ContentValues().apply {
        put("operation_uid", op.operationUid)
        put("transfer_uid", op.transferUid)
        put("wallet_id", op.walletId)
        put("wallet_name", op.walletName)
        put("subscriber_name", op.subscriberName)
        put("subscriber_phone", op.subscriberPhone)
        put("transfer_amount", op.transferAmount)
        put("card_category", op.cardCategory)
        put("card_number", op.cardNumber)
        put("remaining_balance", op.remainingBalance)
        put("sender_address", op.senderAddress)
        put("raw_message", op.rawMessage)
        put("sim", op.sim)
        put("status", op.status.dbValue)
        put("failure_reason", op.failureReason)
        put("timestamp", op.timestamp)
    }

    private fun readOperationCursor(c: android.database.Cursor): WalletOperation = WalletOperation(
        id = c.getLong(0),
        operationUid = c.getString(1),
        transferUid = c.getString(2),
        walletId = c.getLong(3),
        walletName = c.getString(4),
        subscriberName = c.getString(5),
        subscriberPhone = c.getString(6),
        transferAmount = c.getDouble(7),
        cardCategory = c.getInt(8),
        cardNumber = c.getString(9),
        remainingBalance = c.getString(10),
        senderAddress = c.getString(11),
        rawMessage = c.getString(12),
        sim = c.getInt(13),
        status = WalletOperationStatus.fromDb(c.getString(14)),
        failureReason = c.getString(15),
        timestamp = c.getLong(16)
    )
}
