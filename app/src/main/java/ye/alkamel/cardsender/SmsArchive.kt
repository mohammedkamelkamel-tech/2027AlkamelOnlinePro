package ye.alkamel.cardsender

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.Telephony
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Parser for outgoing AlKamel card and loan SMS messages ONLY.
 *
 * Supported formats:
 * 1) شبكة الكامل - كرت 100 ريال
 *    رقم الكرت👈4185439672
 *    (also supports "- رقم الكرت👇\n4185439672")
 * 2) شبكة الكامل - سلفة 100 ريال - رقم الكرت👇
 *    4195588949
 */
object CardSmsArchiveParser {
    const val KIND_CARD = "CARD"
    const val KIND_LOAN = "LOAN"

    data class ParsedCardSms(
        val kind: String,
        val amount: Int,
        val cardNumber: String
    )

    private val PATTERN = Regex(
        pattern = """شبكة\s+الكامل\s*[-–—:]?\s*(كرت|سلف[ةه])\s+([0-9٠-٩۰-۹]+)\s*ريال(?:\s*[-–—:]?\s*|\s+)رقم\s+الكرت[^\d٠-٩۰-۹\r\n]*[\r\n\s]*([0-9٠-٩۰-۹]{4,30})""",
        options = setOf(RegexOption.MULTILINE)
    )

    fun parse(body: String): ParsedCardSms? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        val match = PATTERN.find(trimmed) ?: return null
        val kindWord = match.groupValues[1]
        val amount = normalizeDigits(match.groupValues[2]).toIntOrNull() ?: return null
        if (amount <= 0) return null
        val cardNumber = normalizeDigits(match.groupValues[3]).trim()
        if (cardNumber.length < 4) return null
        val kind = if (kindWord.startsWith("سلف")) KIND_LOAN else KIND_CARD
        return ParsedCardSms(kind = kind, amount = amount, cardNumber = cardNumber)
    }

    internal fun normalizeDigits(input: String): String = buildString(input.length) {
        input.forEach { ch ->
            when (ch) {
                in '٠'..'٩' -> append(('0'.code + (ch.code - '٠'.code)).toChar())
                in '۰'..'۹' -> append(('0'.code + (ch.code - '۰'.code)).toChar())
                else -> append(ch)
            }
        }
    }
}

/**
 * Isolated read-only SMS archive record storing ONLY the latest 5 matching outgoing
 * AlKamel card/loan SMS messages PER RECIPIENT. Never modifies the phone's native SMS provider.
 */
data class ArchivedSms(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val type: Int,
    val amount: Int = 0,
    val cardNumber: String = "",
    val messageKind: String = CardSmsArchiveParser.KIND_CARD,
    val recipientKey: String = ""
) {
    val isLoan: Boolean get() = messageKind == CardSmsArchiveParser.KIND_LOAN
    val typeLabelAr: String get() = if (isLoan) "سلفة" else "كرت"
    val effectiveRecipientKey: String
        get() = recipientKey.ifBlank { SmsArchiveDb.normalizeRecipientKey(address, threadId) }
}

class SmsArchiveDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext, StorageConstants.SMS_ARCHIVE_DB_NAME, null, DB_VERSION
) {
    companion object {
        const val DB_VERSION = 3
        const val MAX_ARCHIVED_MESSAGES_PER_RECIPIENT = 5
        /** Alias kept for compatibility; represents the per-recipient retention limit (5 per person). */
        const val MAX_ARCHIVED_MESSAGES = MAX_ARCHIVED_MESSAGES_PER_RECIPIENT

        /**
         * Canonical recipient identifier so formatting differences (+967 / 00967 / 0 / spaces / dashes)
         * for the same person share the same 5-message rolling bucket.
         */
        fun normalizeRecipientKey(rawAddress: String, fallbackThreadId: Long = -1L): String {
            val trimmed = CardSmsArchiveParser.normalizeDigits(rawAddress).trim()
            val digits = trimmed.filter(Char::isDigit)
            if (digits.isNotEmpty()) {
                val yemeni = when {
                    digits.startsWith("00967") && digits.length == 14 && digits[5] == '7' -> digits.substring(5)
                    digits.startsWith("967") && digits.length == 12 && digits[3] == '7' -> digits.substring(3)
                    digits.startsWith("0") && digits.length == 10 && digits[1] == '7' -> digits.substring(1)
                    digits.length == 9 && digits.startsWith("7") -> digits
                    else -> null
                }
                if (yemeni != null) return yemeni
                if (digits.length >= 5) return digits.trimStart('0').ifEmpty { digits }
            }
            if (trimmed.isNotEmpty()) return trimmed.lowercase(Locale.US)
            return "thread:$fallbackThreadId"
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS sms_archive(
                id INTEGER PRIMARY KEY,
                thread_id INTEGER NOT NULL,
                address TEXT NOT NULL,
                body TEXT NOT NULL,
                date INTEGER NOT NULL,
                type INTEGER NOT NULL,
                amount INTEGER NOT NULL DEFAULT 0,
                card_number TEXT NOT NULL DEFAULT '',
                message_kind TEXT NOT NULL DEFAULT 'CARD',
                recipient_key TEXT NOT NULL DEFAULT ''
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_thread_date ON sms_archive(thread_id,date)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_address ON sms_archive(address)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_date_id ON sms_archive(date DESC, id DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_card_number ON sms_archive(card_number)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_recipient_date ON sms_archive(recipient_key, date DESC, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        ensureSchemaColumns(db)
        pruneNonMatchingAndTrimLocked(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) {
            ensureSchemaColumns(db)
        }
    }

    private fun ensureSchemaColumns(db: SQLiteDatabase) {
        val columns = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info(sms_archive)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            if (nameIdx >= 0) {
                while (c.moveToNext()) columns.add(c.getString(nameIdx))
            }
        }
        if (columns.isEmpty()) {
            onCreate(db)
            return
        }
        if ("amount" !in columns) {
            db.execSQL("ALTER TABLE sms_archive ADD COLUMN amount INTEGER NOT NULL DEFAULT 0")
        }
        if ("card_number" !in columns) {
            db.execSQL("ALTER TABLE sms_archive ADD COLUMN card_number TEXT NOT NULL DEFAULT ''")
        }
        if ("message_kind" !in columns) {
            db.execSQL("ALTER TABLE sms_archive ADD COLUMN message_kind TEXT NOT NULL DEFAULT 'CARD'")
        }
        if ("recipient_key" !in columns) {
            db.execSQL("ALTER TABLE sms_archive ADD COLUMN recipient_key TEXT NOT NULL DEFAULT ''")
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_date_id ON sms_archive(date DESC, id DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_card_number ON sms_archive(card_number)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sms_archive_recipient_date ON sms_archive(recipient_key, date DESC, id DESC)")
    }

    /**
     * Inserts ONLY matching outgoing card/loan SMS messages, avoids duplicates by card number,
     * and trims EACH affected recipient independently so every person retains at most their latest 5 messages
     * without ever deleting messages belonging to other recipients.
     */
    fun upsertBatch(items: List<ArchivedSms>): Int {
        if (items.isEmpty()) return 0

        val parsedUnique = items
            .asSequence()
            .filter { it.type == Telephony.Sms.MESSAGE_TYPE_SENT }
            .mapNotNull { item ->
                val parsed = CardSmsArchiveParser.parse(item.body) ?: return@mapNotNull null
                val key = normalizeRecipientKey(item.address, item.threadId)
                item.copy(
                    amount = parsed.amount,
                    cardNumber = parsed.cardNumber,
                    messageKind = parsed.kind,
                    recipientKey = key
                )
            }
            .sortedWith(compareByDescending<ArchivedSms> { it.date }.thenByDescending { it.id })
            .distinctBy { it.cardNumber }
            .toList()

        if (parsedUnique.isEmpty()) return 0

        val perRecipientBatchCounts = HashMap<String, Int>()
        val normalized = ArrayList<ArchivedSms>(parsedUnique.size)
        for (item in parsedUnique) {
            val count = perRecipientBatchCounts[item.recipientKey] ?: 0
            if (count >= MAX_ARCHIVED_MESSAGES_PER_RECIPIENT) continue
            perRecipientBatchCounts[item.recipientKey] = count + 1
            normalized.add(item)
        }

        if (normalized.isEmpty()) return 0

        val affectedRecipients = LinkedHashSet<String>()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ensureSchemaColumns(db)
            normalized.forEach { item ->
                // Never keep duplicate rows for the same card number
                db.delete("sms_archive", "card_number = ? AND id != ?", arrayOf(item.cardNumber, item.id.toString()))
                val v = ContentValues().apply {
                    put("id", item.id)
                    put("thread_id", item.threadId)
                    put("address", item.address)
                    put("body", item.body)
                    put("date", item.date)
                    put("type", Telephony.Sms.MESSAGE_TYPE_SENT)
                    put("amount", item.amount)
                    put("card_number", item.cardNumber)
                    put("message_kind", item.messageKind)
                    put("recipient_key", item.recipientKey)
                }
                db.insertWithOnConflict("sms_archive", null, v, SQLiteDatabase.CONFLICT_REPLACE)
                affectedRecipients.add(item.recipientKey)
            }
            affectedRecipients.forEach { recipientKey ->
                trimRecipientToLatestFiveLocked(db, recipientKey)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return normalized.size
    }

    /**
     * Purges any non-matching or non-outgoing rows (e.g., after restoring an older backup),
     * deduplicates by card number, backfills recipient_key, trims EACH recipient independently
     * to their latest 5 messages, and compacts the SQLite file.
     */
    fun pruneAndCompact() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ensureSchemaColumns(db)
            pruneNonMatchingAndTrimLocked(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        runCatching {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { while (it.moveToNext()) { } }
            db.execSQL("VACUUM")
        }
    }

    private fun pruneNonMatchingAndTrimLocked(db: SQLiteDatabase) {
        val valid = mutableListOf<ArchivedSms>()
        db.rawQuery(
            "SELECT id, thread_id, address, body, date, type FROM sms_archive ORDER BY date DESC, id DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(5)
                if (type != Telephony.Sms.MESSAGE_TYPE_SENT) continue
                val body = c.getString(3) ?: ""
                val parsed = CardSmsArchiveParser.parse(body) ?: continue
                val threadId = c.getLong(1)
                val address = c.getString(2) ?: ""
                valid.add(
                    ArchivedSms(
                        id = c.getLong(0),
                        threadId = threadId,
                        address = address,
                        body = body,
                        date = c.getLong(4),
                        type = Telephony.Sms.MESSAGE_TYPE_SENT,
                        amount = parsed.amount,
                        cardNumber = parsed.cardNumber,
                        messageKind = parsed.kind,
                        recipientKey = normalizeRecipientKey(address, threadId)
                    )
                )
            }
        }

        val perRecipientCounts = HashMap<String, Int>()
        val keep = ArrayList<ArchivedSms>()
        valid
            .sortedWith(compareByDescending<ArchivedSms> { it.date }.thenByDescending { it.id })
            .distinctBy { it.cardNumber }
            .forEach { item ->
                val count = perRecipientCounts[item.recipientKey] ?: 0
                if (count < MAX_ARCHIVED_MESSAGES_PER_RECIPIENT) {
                    perRecipientCounts[item.recipientKey] = count + 1
                    keep.add(item)
                }
            }

        db.delete("sms_archive", null, null)
        keep.forEach { item ->
            val v = ContentValues().apply {
                put("id", item.id)
                put("thread_id", item.threadId)
                put("address", item.address)
                put("body", item.body)
                put("date", item.date)
                put("type", Telephony.Sms.MESSAGE_TYPE_SENT)
                put("amount", item.amount)
                put("card_number", item.cardNumber)
                put("message_kind", item.messageKind)
                put("recipient_key", item.recipientKey)
            }
            db.insertWithOnConflict("sms_archive", null, v, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun trimRecipientToLatestFiveLocked(db: SQLiteDatabase, recipientKey: String) {
        db.execSQL(
            """DELETE FROM sms_archive
               WHERE recipient_key = ?
                 AND id NOT IN (
                     SELECT id FROM sms_archive
                     WHERE recipient_key = ?
                     ORDER BY date DESC, id DESC
                     LIMIT $MAX_ARCHIVED_MESSAGES_PER_RECIPIENT
                 )""",
            arrayOf(recipientKey, recipientKey)
        )
    }

    fun count(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM sms_archive", null
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Number of distinct recipients currently stored in the archive. */
    fun recipientCount(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(DISTINCT CASE WHEN recipient_key != '' THEN recipient_key ELSE address END) FROM sms_archive",
        null
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun maxArchivedId(): Long = readableDatabase.rawQuery(
        "SELECT COALESCE(MAX(id),0) FROM sms_archive", null
    ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

    /**
     * Returns all archived matching outgoing card/loan SMS messages (capped at latest 5 per recipient)
     * ordered newest -> oldest, optionally filtered by [query].
     */
    fun latestMessages(query: String = ""): List<ArchivedSms> {
        val out = mutableListOf<ArchivedSms>()
        val sql = """SELECT id, thread_id, address, body, date, type, amount, card_number, message_kind, recipient_key
            FROM sms_archive
            ORDER BY date DESC, id DESC"""
        readableDatabase.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) out.add(read(c))
        }
        val q = query.trim()
        if (q.isEmpty()) return out
        return out.filter { msg ->
            msg.address.contains(q, ignoreCase = true) ||
                msg.effectiveRecipientKey.contains(q, ignoreCase = true) ||
                msg.cardNumber.contains(q, ignoreCase = true) ||
                msg.amount.toString().contains(q) ||
                msg.body.contains(q, ignoreCase = true) ||
                msg.typeLabelAr.contains(q, ignoreCase = true)
        }
    }

    fun messagesForRecipient(rawAddress: String): List<ArchivedSms> {
        val key = normalizeRecipientKey(rawAddress)
        return latestMessages().filter { it.effectiveRecipientKey == key }
    }

    fun conversations(): List<ArchivedSms> = latestMessages()

    fun messages(threadId: Long, query: String = ""): List<ArchivedSms> =
        latestMessages(query).filter { it.threadId == threadId }

    fun search(query: String): List<ArchivedSms> = latestMessages(query)

    private fun read(c: Cursor): ArchivedSms {
        val threadId = c.getLong(1)
        val address = c.getString(2) ?: ""
        val body = c.getString(3) ?: ""
        val storedAmount = if (c.columnCount > 6) c.getInt(6) else 0
        val storedCard = if (c.columnCount > 7) c.getString(7).orEmpty() else ""
        val storedKind = if (c.columnCount > 8) c.getString(8).orEmpty() else ""
        val storedRecipientKey = if (c.columnCount > 9) c.getString(9).orEmpty() else ""
        val parsed = if (storedAmount <= 0 || storedCard.isBlank() || storedKind.isBlank()) {
            CardSmsArchiveParser.parse(body)
        } else null
        return ArchivedSms(
            id = c.getLong(0),
            threadId = threadId,
            address = address,
            body = body,
            date = c.getLong(4),
            type = c.getInt(5),
            amount = if (storedAmount > 0) storedAmount else (parsed?.amount ?: 0),
            cardNumber = storedCard.ifBlank { parsed?.cardNumber.orEmpty() },
            messageKind = storedKind.ifBlank { parsed?.kind ?: CardSmsArchiveParser.KIND_CARD },
            recipientKey = storedRecipientKey.ifBlank { normalizeRecipientKey(address, threadId) }
        )
    }
}

object SmsArchiveGate {
    /** Serializes archive writes and backup snapshots without touching core app storage. */
    val lock = Any()
}

object SmsArchiveSync {
    private const val KEY_LAST_PROVIDER_ID = "last_provider_id"
    private const val KEY_V3_PER_RECIPIENT_SEEDED = "archive_v3_per_recipient_seeded"

    /**
     * Reads ONLY outgoing sent SMS from the phone's SMS provider (strictly read-only:
     * never modifies or deletes any message in the phone's SMS app), filters for the two
     * AlKamel card/loan formats, and keeps at most the latest 5 matching messages PER RECIPIENT
     * in the app's archive DB.
     */
    fun run(context: Context, forceFullScan: Boolean = false): Int = synchronized(SmsArchiveGate.lock) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.READ_SMS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return -1

        val prefs = context.getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_SYNC, Context.MODE_PRIVATE)
        val alreadySeeded = prefs.getBoolean(KEY_V3_PER_RECIPIENT_SEEDED, false)
        val db = SmsArchiveDb(context)
        val shouldScanAll = forceFullScan || !alreadySeeded
        val lastId = if (shouldScanAll) 0L else prefs.getLong(KEY_LAST_PROVIDER_ID, 0L)

        val projection = arrayOf("_id", "thread_id", "address", "body", "date", "type")
        val sentType = Telephony.Sms.MESSAGE_TYPE_SENT.toString()

        try {
            val selection = if (lastId > 0L) "type = ? AND _id > ?" else "type = ?"
            val selectionArgs = if (lastId > 0L) arrayOf(sentType, lastId.toString()) else arrayOf(sentType)

            // Read newest outgoing messages first and collect up to 5 unique matching messages PER RECIPIENT.
            val cursor = context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "date DESC, _id DESC"
            ) ?: error("تعذر الوصول إلى سجل رسائل SMS")

            val matches = ArrayList<ArchivedSms>()
            val seenCards = HashSet<String>()
            val perRecipientCounts = HashMap<String, Int>()
            var highestSeenId = lastId

            cursor.use { c ->
                val idIdx = c.getColumnIndexOrThrow("_id")
                val threadIdx = c.getColumnIndexOrThrow("thread_id")
                val addressIdx = c.getColumnIndexOrThrow("address")
                val bodyIdx = c.getColumnIndexOrThrow("body")
                val dateIdx = c.getColumnIndexOrThrow("date")
                val typeIdx = c.getColumnIndexOrThrow("type")

                while (c.moveToNext()) {
                    val providerId = c.getLong(idIdx)
                    if (providerId > highestSeenId) highestSeenId = providerId

                    val kind = c.getInt(typeIdx)
                    if (kind != Telephony.Sms.MESSAGE_TYPE_SENT) continue

                    val body = c.getString(bodyIdx) ?: continue
                    val parsed = CardSmsArchiveParser.parse(body) ?: continue
                    if (!seenCards.add(parsed.cardNumber)) continue

                    val threadId = c.getLong(threadIdx)
                    val address = c.getString(addressIdx) ?: ""
                    val recipientKey = SmsArchiveDb.normalizeRecipientKey(address, threadId)
                    val recipientCount = perRecipientCounts[recipientKey] ?: 0
                    if (recipientCount >= SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT) {
                        // Already collected the latest 5 messages for this person; continue for other recipients.
                        continue
                    }
                    perRecipientCounts[recipientKey] = recipientCount + 1

                    matches.add(
                        ArchivedSms(
                            id = providerId,
                            threadId = threadId,
                            address = address,
                            body = body,
                            date = c.getLong(dateIdx),
                            type = Telephony.Sms.MESSAGE_TYPE_SENT,
                            amount = parsed.amount,
                            cardNumber = parsed.cardNumber,
                            messageKind = parsed.kind,
                            recipientKey = recipientKey
                        )
                    )
                }
            }

            // Capture the true max sent _id so we don't rescan older rows unnecessarily on next run.
            if (shouldScanAll) {
                context.contentResolver.query(
                    Telephony.Sms.CONTENT_URI,
                    arrayOf("_id"),
                    "type = ?",
                    arrayOf(sentType),
                    "_id DESC"
                )?.use { maxCur ->
                    if (maxCur.moveToFirst()) {
                        val topId = maxCur.getLong(0)
                        if (topId > highestSeenId) highestSeenId = topId
                    }
                }
            }

            val imported = if (matches.isNotEmpty()) db.upsertBatch(matches) else 0
            db.pruneAndCompact()

            prefs.edit()
                .putLong(KEY_LAST_PROVIDER_ID, highestSeenId)
                .putBoolean(KEY_V3_PER_RECIPIENT_SEEDED, true)
                .commit()

            return imported
        } finally {
            db.close()
        }
    }
}

class SmsArchiveSyncWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_STATUS, Context.MODE_PRIVATE)
        return try {
            val result = SmsArchiveSync.run(applicationContext)
            if (result < 0) {
                prefs.edit().putString("sync_status", "permission_denied").apply()
            } else {
                prefs.edit()
                    .putString("sync_status", "ok")
                    .putLong("last_sync_time", System.currentTimeMillis())
                    .apply()
            }
            Result.success()
        } catch (_: Exception) {
            prefs.edit().putString("sync_status", "error").apply()
            // Keep the periodic schedule alive; the next attempt is on the six-hour cadence.
            Result.success()
        }
    }
}

class SmsArchiveBackupWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_STATUS, Context.MODE_PRIVATE)
        return try {
            SmsArchiveBackup.create(applicationContext)
            prefs.edit()
                .putString("backup_status", "ok")
                .putLong("last_backup_time", System.currentTimeMillis())
                .apply()
            Result.success()
        } catch (_: Exception) {
            prefs.edit().putString("backup_status", "error").apply()
            // Keep the periodic schedule alive; the next attempt is on the daily cadence.
            Result.success()
        }
    }
}

object SmsArchiveBackup {
    fun create(context: Context): File = synchronized(SmsArchiveGate.lock) {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, StorageConstants.SMS_ARCHIVE_BACKUP_DIR)
        if (!dir.exists() && !dir.mkdirs()) error("تعذر إنشاء مجلد النسخ الاحتياطية")
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val target = File(dir, "${StorageConstants.SMS_ARCHIVE_BACKUP_PREFIX}$stamp.zip")
        val db = context.getDatabasePath(StorageConstants.SMS_ARCHIVE_DB_NAME)
        if (!db.exists()) error("لا توجد قاعدة بيانات للأرشيف حتى الآن")

        // Enforce strict per-recipient 5-message limit and VACUUM before packaging so backups stay compact.
        SmsArchiveDb(context).use { it.pruneAndCompact() }

        val temp = File(dir, target.name + ".tmp")
        val verifyDb = File(dir, db.name + ".verify")
        val previous = File(dir, target.name + ".previous")
        try {
            if (temp.exists()) temp.delete()
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(db.name))
                db.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            // Verify ZIP readability, SQLite integrity, and strict per-recipient 5-message cap before publishing.
            java.util.zip.ZipFile(temp).use { z ->
                val entries = z.entries()
                require(entries.hasMoreElements()) { "ملف النسخة الاحتياطية فارغ" }
                val entry = entries.nextElement()
                require(entry.name == db.name && !entries.hasMoreElements()) { "محتويات النسخة الاحتياطية غير متوقعة" }
                z.getInputStream(entry).use { input ->
                    verifyDb.outputStream().buffered().use { output -> input.copyTo(output) }
                }
            }
            val verify = SQLiteDatabase.openDatabase(verifyDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                verify.rawQuery("PRAGMA quick_check", null).use { c ->
                    if (!c.moveToFirst() || c.getString(0) != "ok") error("قاعدة بيانات النسخة الاحتياطية غير سليمة")
                }
                verify.rawQuery(
                    """SELECT recipient_key, COUNT(*) AS cnt
                       FROM sms_archive
                       GROUP BY recipient_key
                       HAVING cnt > ${SmsArchiveDb.MAX_ARCHIVED_MESSAGES_PER_RECIPIENT}""",
                    null
                ).use { c ->
                    if (c.moveToFirst()) {
                        error("عدد رسائل أحد المستلمين في النسخة الاحتياطية يتجاوز الحد المسموح (5 رسائل لكل شخص)")
                    }
                }
            } finally {
                verify.close()
            }

            if (previous.exists() && !previous.delete()) error("تعذر تنظيف النسخة السابقة المؤقتة")
            if (target.exists() && !target.renameTo(previous)) error("تعذر تجهيز نسخة اليوم للاستبدال")
            if (!temp.renameTo(target)) {
                if (previous.exists()) previous.renameTo(target)
                error("تعذر اعتماد ملف النسخة الاحتياطية")
            }
            previous.delete()
            target
        } finally {
            temp.delete()
            verifyDb.delete()
        }
    }
}
