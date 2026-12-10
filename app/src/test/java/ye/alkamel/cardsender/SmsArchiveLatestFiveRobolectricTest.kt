package ye.alkamel.cardsender

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/**
 * Exhaustive Robolectric tests for the per-recipient 5-message outgoing Card/Loan SMS Archive:
 * 1. Exact pattern parsing for both card & loan templates + rejection of non-matching messages.
 * 2. Outgoing-only filtering (never saves incoming SMS).
 * 3. Strict 5-message rolling cap PER RECIPIENT (6th for person A deletes ONLY person A's oldest,
 *    never touching person B or person C; +967/00967/077 formats normalize to the same person).
 * 4. Deduplication by card number (no duplicate entries).
 * 5. Read-only phone SMS sync (never deletes or modifies phone SMS provider) keeping latest 5 per person.
 * 6. Compact backups & legacy DB upgrade pruning to max 5 matching records per recipient.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmsArchiveLatestFiveRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        context.deleteDatabase(StorageConstants.SMS_ARCHIVE_DB_NAME)
        context.getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_SYNC, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `parser matches both exact card and loan formats and rejects unrelated SMS`() {
        val card1 = CardSmsArchiveParser.parse(
            "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈4185439672"
        )
        assertNotNull(card1)
        assertEquals(CardSmsArchiveParser.KIND_CARD, card1!!.kind)
        assertEquals(100, card1.amount)
        assertEquals("4185439672", card1.cardNumber)

        val loan1 = CardSmsArchiveParser.parse(
            "شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n4195588949"
        )
        assertNotNull(loan1)
        assertEquals(CardSmsArchiveParser.KIND_LOAN, loan1!!.kind)
        assertEquals(100, loan1.amount)
        assertEquals("4195588949", loan1.cardNumber)

        // Varying amounts, card numbers, inline dash, and Arabic-Indic digits
        val card2 = CardSmsArchiveParser.parse(
            "شبكة الكامل - كرت ٥٠٠ ريال - رقم الكرت👇\n٩٩٨٨٧٧٦٦٥٥"
        )
        assertNotNull(card2)
        assertEquals(CardSmsArchiveParser.KIND_CARD, card2!!.kind)
        assertEquals(500, card2.amount)
        assertEquals("9988776655", card2.cardNumber)

        // Unrelated messages MUST be rejected
        assertNull(CardSmsArchiveParser.parse("تم استلام حوالة بمبلغ 100 ريال من 771234567"))
        assertNull(CardSmsArchiveParser.parse("رمز التحقق الخاص بك هو 418543"))
        assertNull(CardSmsArchiveParser.parse("شبكة أخرى - كرت 100 ريال\nرقم الكرت👈4185439672"))
        assertNull(CardSmsArchiveParser.parse("شبكة الكامل - كرت 0 ريال\nرقم الكرت👈4185439672"))
        assertNull(CardSmsArchiveParser.parse("شبكة الكامل - كرت 100 ريال\nبدون رقم"))
        assertNull(CardSmsArchiveParser.parse(""))
    }

    @Test
    fun `archive keeps latest 5 per recipient independently and never evicts other recipients`() {
        SmsArchiveDb(context).use { db ->
            val personA = "771111111"
            val personB = "772222222"
            val personC = "773333333"

            // Insert 5 messages for Person A
            for (i in 1..5) {
                val body = if (i % 2 == 0) {
                    "شبكة الكامل - سلفة ${i * 100} ريال - رقم الكرت👇\n410000000$i"
                } else {
                    "شبكة الكامل - كرت ${i * 100} ريال\nرقم الكرت👈410000000$i"
                }
                db.upsertBatch(
                    listOf(
                        ArchivedSms(
                            id = i.toLong(),
                            threadId = 10L,
                            address = personA,
                            body = body,
                            date = 1_700_000_000_000L + i * 60_000L,
                            type = Telephony.Sms.MESSAGE_TYPE_SENT
                        )
                    )
                )
            }
            assertEquals(5, db.count())
            assertEquals(1, db.recipientCount())
            assertEquals(listOf(5L, 4L, 3L, 2L, 1L), db.messagesForRecipient(personA).map { it.id })

            // Insert 5 messages for Person B and 3 messages for Person C -> ALL 13 must be retained!
            val batchBC = mutableListOf<ArchivedSms>()
            for (i in 1..5) {
                batchBC.add(
                    ArchivedSms(
                        id = 20L + i,
                        threadId = 20L,
                        address = personB,
                        body = "شبكة الكامل - كرت 200 ريال\nرقم الكرت👈420000000$i",
                        date = 1_700_001_000_000L + i * 60_000L,
                        type = Telephony.Sms.MESSAGE_TYPE_SENT
                    )
                )
            }
            for (i in 1..3) {
                batchBC.add(
                    ArchivedSms(
                        id = 30L + i,
                        threadId = 30L,
                        address = personC,
                        body = "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈430000000$i",
                        date = 1_700_002_000_000L + i * 60_000L,
                        type = Telephony.Sms.MESSAGE_TYPE_SENT
                    )
                )
            }
            db.upsertBatch(batchBC)
            assertEquals(13, db.count())
            assertEquals(3, db.recipientCount())
            assertEquals(5, db.messagesForRecipient(personA).size)
            assertEquals(5, db.messagesForRecipient(personB).size)
            assertEquals(3, db.messagesForRecipient(personC).size)

            // Non-matching outgoing & incoming matching messages MUST be ignored
            db.upsertBatch(
                listOf(
                    ArchivedSms(99L, 99L, "779999999", "رسالة عادية غير مطابقة", 1_700_009_000_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
                    ArchivedSms(100L, 100L, "778888888", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈9999999999", 1_700_009_500_000L, Telephony.Sms.MESSAGE_TYPE_INBOX)
                )
            )
            assertEquals(13, db.count())

            // Insert 6th message for Person A using +967 prefix -> deletes ONLY Person A's oldest (#1),
            // leaving Person A with [6,5,4,3,2] and Person B (5) & Person C (3) completely untouched!
            db.upsertBatch(
                listOf(
                    ArchivedSms(
                        id = 6L,
                        threadId = 10L,
                        address = "+967$personA",
                        body = "شبكة الكامل - كرت 250 ريال\nرقم الكرت👈4100000006",
                        date = 1_700_003_000_000L,
                        type = Telephony.Sms.MESSAGE_TYPE_SENT
                    )
                )
            )
            assertEquals(13, db.count())
            assertEquals(3, db.recipientCount())
            val personAMsgs = db.messagesForRecipient(personA)
            assertEquals(listOf(6L, 5L, 4L, 3L, 2L), personAMsgs.map { it.id })
            assertEquals("4100000006", personAMsgs.first().cardNumber)
            assertEquals(250, personAMsgs.first().amount)
            assertFalse(personAMsgs.first().isLoan)
            assertTrue(personAMsgs[2].isLoan) // id 4 was loan
            // Person B and C untouched
            assertEquals(listOf(25L, 24L, 23L, 22L, 21L), db.messagesForRecipient(personB).map { it.id })
            assertEquals(listOf(33L, 32L, 31L), db.messagesForRecipient(personC).map { it.id })

            // Duplicate card number MUST NOT duplicate rows or evict another message
            db.upsertBatch(
                listOf(
                    ArchivedSms(
                        id = 60L,
                        threadId = 10L,
                        address = "00967$personA",
                        body = "شبكة الكامل - كرت 250 ريال\nرقم الكرت👈4100000006",
                        date = 1_700_003_001_000L,
                        type = Telephony.Sms.MESSAGE_TYPE_SENT
                    )
                )
            )
            assertEquals(13, db.count())
            assertEquals(
                listOf("4100000006", "4100000005", "4100000004", "4100000003", "4100000002"),
                db.messagesForRecipient(personA).map { it.cardNumber }
            )
        }
    }

    @Test
    fun `sync reads outgoing SMS read-only never deletes from phone SMS provider and caps at 5 per recipient`() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_SMS)

        val fakeRows = mutableListOf(
            // Incoming & non-matching outgoing (must be ignored)
            FakeSmsRow(1, 1, "Jawali", "تم استلام 100 ريال", 1_700_000_001_000L, Telephony.Sms.MESSAGE_TYPE_INBOX),
            FakeSmsRow(2, 2, "771000000", "أهلاً بك", 1_700_000_002_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            // Person A: 7 matching outgoing SMS -> archive keeps latest 5 (A3..A7)
            FakeSmsRow(11, 10, "771111111", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈1111111001", 1_700_000_011_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(12, 10, "771111111", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈1111111002", 1_700_000_012_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(13, 10, "771111111", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈1111111003", 1_700_000_013_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(14, 10, "+967771111111", "شبكة الكامل - كرت 200 ريال\nرقم الكرت👈1111111004", 1_700_000_014_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(15, 10, "771111111", "شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n1111111005", 1_700_000_015_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(16, 10, "771111111", "شبكة الكامل - كرت 250 ريال\nرقم الكرت👈1111111006", 1_700_000_016_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(17, 10, "771111111", "شبكة الكامل - كرت 500 ريال\nرقم الكرت👈1111111007", 1_700_000_017_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            // Person B: 6 matching outgoing SMS -> archive keeps latest 5 (B2..B6)
            FakeSmsRow(21, 20, "772222222", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈2222222001", 1_700_000_021_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(22, 20, "772222222", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈2222222002", 1_700_000_022_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(23, 20, "772222222", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈2222222003", 1_700_000_023_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(24, 20, "772222222", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈2222222004", 1_700_000_024_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(25, 20, "772222222", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈2222222005", 1_700_000_025_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(26, 20, "772222222", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈2222222006", 1_700_000_026_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            // Person C: 2 matching outgoing SMS -> keeps both (C1..C2)
            FakeSmsRow(31, 30, "773333333", "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈3333333001", 1_700_000_031_000L, Telephony.Sms.MESSAGE_TYPE_SENT),
            FakeSmsRow(32, 30, "773333333", "شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n3333333002", 1_700_000_032_000L, Telephony.Sms.MESSAGE_TYPE_SENT)
        )

        val provider = FakeSmsContentProvider(fakeRows)
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("sms", provider)

        val imported1 = SmsArchiveSync.run(context)
        assertEquals(12, imported1) // 5 (A) + 5 (B) + 2 (C)
        assertEquals(0, provider.deleteCalls)
        assertEquals(0, provider.updateCalls)
        assertEquals(17, fakeRows.size) // Phone SMS untouched!

        SmsArchiveDb(context).use { db ->
            assertEquals(12, db.count())
            assertEquals(3, db.recipientCount())
            assertEquals(
                listOf("1111111007", "1111111006", "1111111005", "1111111004", "1111111003"),
                db.messagesForRecipient("771111111").map { it.cardNumber }
            )
            assertEquals(
                listOf("2222222006", "2222222005", "2222222004", "2222222003", "2222222002"),
                db.messagesForRecipient("772222222").map { it.cardNumber }
            )
            assertEquals(
                listOf("3333333002", "3333333001"),
                db.messagesForRecipient("773333333").map { it.cardNumber }
            )
        }

        // New 8th message arrives for Person A -> evicts ONLY Person A's oldest ("1111111003"),
        // leaving Person B (5) and Person C (2) untouched!
        fakeRows.add(
            FakeSmsRow(
                33, 10, "771111111",
                "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈1111111008",
                1_700_000_040_000L,
                Telephony.Sms.MESSAGE_TYPE_SENT
            )
        )
        val imported2 = SmsArchiveSync.run(context)
        assertEquals(1, imported2)
        assertEquals(0, provider.deleteCalls)
        assertEquals(0, provider.updateCalls)
        assertEquals(18, fakeRows.size) // Phone SMS STILL completely untouched!

        SmsArchiveDb(context).use { db ->
            assertEquals(12, db.count())
            assertEquals(3, db.recipientCount())
            assertEquals(
                listOf("1111111008", "1111111007", "1111111006", "1111111005", "1111111004"),
                db.messagesForRecipient("771111111").map { it.cardNumber }
            )
            assertEquals(5, db.messagesForRecipient("772222222").size)
            assertEquals(2, db.messagesForRecipient("773333333").size)
        }
    }

    @Test
    fun `legacy v1 database upgrade and backup strictly prune to latest 5 matching outgoing SMS per recipient`() {
        val dbFile = context.getDatabasePath(StorageConstants.SMS_ARCHIVE_DB_NAME)
        dbFile.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            raw.execSQL(
                "CREATE TABLE sms_archive(id INTEGER PRIMARY KEY, thread_id INTEGER NOT NULL, address TEXT NOT NULL, body TEXT NOT NULL, date INTEGER NOT NULL, type INTEGER NOT NULL)"
            )
            // Insert 50 noise rows
            for (i in 1..50) {
                raw.execSQL(
                    "INSERT INTO sms_archive VALUES ($i, $i, 'Jawali', 'رسالة حوالة قديمة رقم $i', ${1_700_000_000_000L + i}, 1)"
                )
            }
            // Insert 7 matching rows for Person A and 6 matching rows for Person B
            for (i in 1..7) {
                val id = 100 + i
                val body = "شبكة الكامل - كرت ${i * 50} ريال\nرقم الكرت👈50000000${i.toString().padStart(2, '0')}"
                raw.execSQL(
                    "INSERT INTO sms_archive VALUES ($id, 10, '771000001', '$body', ${1_700_001_000_000L + i * 1000L}, 2)"
                )
            }
            for (i in 1..6) {
                val id = 200 + i
                val body = "شبكة الكامل - كرت ${i * 50} ريال\nرقم الكرت👈60000000${i.toString().padStart(2, '0')}"
                raw.execSQL(
                    "INSERT INTO sms_archive VALUES ($id, 20, '772000002', '$body', ${1_700_002_000_000L + i * 1000L}, 2)"
                )
            }
            raw.version = 1
        } finally {
            raw.close()
        }

        // Opening SmsArchiveDb triggers v1 -> v3 upgrade and prunes EACH recipient down to latest 5 (5 + 5 = 10)
        SmsArchiveDb(context).use { db ->
            assertEquals(10, db.count())
            assertEquals(2, db.recipientCount())
            assertEquals(
                listOf("5000000007", "5000000006", "5000000005", "5000000004", "5000000003"),
                db.messagesForRecipient("771000001").map { it.cardNumber }
            )
            assertEquals(
                listOf("6000000006", "6000000005", "6000000004", "6000000003", "6000000002"),
                db.messagesForRecipient("772000002").map { it.cardNumber }
            )
        }

        // Creating standalone archive backup ZIP verifies strictly <= 5 rows PER RECIPIENT inside ZIP (10 total)
        val zipFile = SmsArchiveBackup.create(context)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)
        val extracted = File(context.cacheDir, "verified_compact.db").apply { delete() }
        ZipFile(zipFile).use { z ->
            val entry = z.getEntry(StorageConstants.SMS_ARCHIVE_DB_NAME)
            assertNotNull(entry)
            z.getInputStream(entry).use { input -> extracted.outputStream().use { input.copyTo(it) } }
        }
        val check = SQLiteDatabase.openDatabase(extracted.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            check.rawQuery("SELECT COUNT(*) FROM sms_archive", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(10, c.getInt(0))
            }
            check.rawQuery("SELECT recipient_key, COUNT(*) FROM sms_archive GROUP BY recipient_key", null).use { c ->
                var groups = 0
                while (c.moveToNext()) {
                    groups++
                    assertEquals(5, c.getInt(1))
                }
                assertEquals(2, groups)
            }
        } finally {
            check.close()
            extracted.delete()
        }
    }

    private data class FakeSmsRow(
        val id: Long,
        val threadId: Long,
        val address: String,
        val body: String,
        val date: Long,
        val type: Int
    )

    private class FakeSmsContentProvider(
        private val rows: List<FakeSmsRow>
    ) : ContentProvider() {
        var deleteCalls = 0
        var updateCalls = 0

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = projection ?: arrayOf("_id", "thread_id", "address", "body", "date", "type")
            val cursor = MatrixCursor(cols)
            val filtered = rows.filter { row ->
                val typeOk = if (selection?.contains("type = ?") == true && !selectionArgs.isNullOrEmpty()) {
                    row.type == selectionArgs[0].toInt()
                } else true
                val idOk = if (selection?.contains("_id > ?") == true && selectionArgs != null && selectionArgs.size >= 2) {
                    row.id > selectionArgs[1].toLong()
                } else true
                typeOk && idOk
            }
            val sorted = when {
                sortOrder?.contains("date DESC") == true ->
                    filtered.sortedWith(compareByDescending<FakeSmsRow> { it.date }.thenByDescending { it.id })
                sortOrder?.contains("_id DESC") == true ->
                    filtered.sortedByDescending { it.id }
                else -> filtered.sortedBy { it.id }
            }
            sorted.forEach { row ->
                val values = cols.map { col ->
                    when (col) {
                        "_id" -> row.id
                        "thread_id" -> row.threadId
                        "address" -> row.address
                        "body" -> row.body
                        "date" -> row.date
                        "type" -> row.type
                        else -> null
                    }
                }.toTypedArray()
                cursor.addRow(values)
            }
            return cursor
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCalls++
            return 0
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            updateCalls++
            return 0
        }
    }
}
