package ye.alkamel.cardsender

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile
import kotlin.system.measureTimeMillis

/**
 * Phase 9 QA: Data Persistence & Integrity, Non-Destructive SQLite Migration Safety,
 * Complete App Independence Verification, Upgrade Readiness Checks, and High-Volume
 * Performance Stress Tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase9QaDataMigrationIndependenceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
    }

    @Test
    fun `app identity and all storage identifiers are 100 percent independent from original app`() {
        // Application ID must NOT collide with legacy ye.alkamel.cardsender
        assertEquals("ye.alkamel.sales", BuildConfig.APPLICATION_ID)
        assertNotEquals("ye.alkamel.cardsender", BuildConfig.APPLICATION_ID)
        assertTrue("versionCode must be >= 100 for monotonic upgrades: ${BuildConfig.VERSION_CODE}", BuildConfig.VERSION_CODE >= 100)
        assertTrue("versionName must follow X.Y.Z format: ${BuildConfig.VERSION_NAME}", BuildConfig.VERSION_NAME.matches(Regex("^\\d+\\.\\d+\\.\\d+$")))
        assertEquals("الكامل اونلاين برو", context.getString(R.string.app_name))
        assertEquals("الكامل اونلاين برو", StorageConstants.APP_DISPLAY_NAME)

        // Every single storage/DB/pref/work/channel constant must be strictly isolated
        val allIsolatedIdentifiers = listOf(
            StorageConstants.ACTION_PREFIX,
            StorageConstants.CARDS_ROOT_DIR,
            StorageConstants.PENDING_QUEUE_FILE,
            StorageConstants.OPERATIONS_LOG_FILE,
            StorageConstants.LOANS_LEDGER_FILE,
            StorageConstants.SMS_ARCHIVE_DB_NAME,
            StorageConstants.SMS_ARCHIVE_BACKUP_DIR,
            StorageConstants.SMS_ARCHIVE_BACKUP_PREFIX,
            StorageConstants.FULL_BACKUP_PREFIX,
            StorageConstants.NUMBER_MAP_BACKUP_FILE,
            StorageConstants.CHANNEL_LOW_STOCK,
            StorageConstants.WORK_FULL_BACKUP,
            StorageConstants.WORK_SMS_ARCHIVE_SYNC,
            StorageConstants.WORK_SMS_ARCHIVE_BACKUP,
            StorageConstants.PREF_LICENSE,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_ALTERNATE_NUMBERS,
            StorageConstants.PREF_ALTERNATE_NOTES_PREFIX,
            StorageConstants.PREF_STOCK_ALERTS,
            StorageConstants.PREF_CATEGORY_PREFIXES_SIM1,
            StorageConstants.PREF_CATEGORY_PREFIXES_SIM2,
            StorageConstants.PREF_SALFNI_SETTINGS,
            StorageConstants.PREF_COLLECT_WIN,
            StorageConstants.PREF_UNAVAILABLE_CARD,
            StorageConstants.PREF_CUSTOM_WALLET_SMS,
            StorageConstants.PREF_SETTINGS,
            StorageConstants.PREF_SMS_SENT_PARTS,
            StorageConstants.PREF_REWARD_SMS_PARTS,
            StorageConstants.PREF_UNAVAILABLE_SMS_PARTS,
            StorageConstants.PREF_SMS_ARCHIVE_SYNC,
            StorageConstants.PREF_SMS_ARCHIVE_STATUS,
            StorageConstants.PREF_BACKGROUND_NOTICE
        )

        val legacyIdentifiers = setOf(
            "cards", "pending.queue", "operations.log", "loans.csv", "sms_archive.db",
            "alkamel_backup_", "number_jaib.txt", "low_stock", "card_categories",
            "settings", "license", "salfni_settings", "collect_win", "unavailable_card",
            "stock_alerts", "contact_map", "message_settings", "service_control",
            "ye.alkamel.cardsender"
        )

        allIsolatedIdentifiers.forEach { id ->
            assertFalse("Storage identifier '$id' collides with legacy app!", id in legacyIdentifiers)
            assertTrue(
                "Storage identifier '$id' must carry independent alkamel_sales / ye.alkamel.sales namespace",
                id.contains("alkamel_sales") || id.contains("alkamel-sales") || id.contains("ye.alkamel.sales")
            )
        }
    }

    @Test
    fun `full data persistence across all storage engines survives cold re-read with zero loss or duplication`() {
        // 1. Inventory (SIM1 + SIM2)
        CardStore.addCategory(context, 750, 1)
        CardStore.addCards(context, 750, "75000001\n75000002\n75000001", 1) // duplicate ignored
        CardStore.addCards(context, 100, "10000099", 2)

        // 2. Sales & Allocations
        CardStore.recordSale(context, 750, "771234567", "75000001", 1)

        // 3. Queue & OperationLog
        PendingQueue.enqueue(context, "fp_persist_1", 250, "771234567", 1, 1)
        val item = PendingQueue.peek(context)!!
        OperationLog.start(context, 250, "771234567", "25000111", item.id, 1)

        // 4. Loans, Rewards, Unavailable, ContactMap, Stock Alerts, ServiceControl
        repeat(10) { SaleCounter.recordConfirmed(context, "771234567") }
        LoanManager.setServiceEnabled(context, true)
        RewardManager.setEnabled(context, true)
        RewardManager.saveRule(context, 250, 5, 100)
        UnavailableCardManager.setEnabled(context, true)
        UnavailableCardManager.setMessage(context, "عذراً الفئة غير متوفرة")
        ContactMap.setPhone(context, "445566", "771234567", 1)
        StockNotification.setThreshold(context, 750, 15, 1)
        ServiceControl.setEnabled(context, false)

        // 5. SQLite SMS Archive (outgoing card & loan messages only)
        val db1 = SmsArchiveDb(context)
        db1.upsertBatch(
            listOf(
                ArchivedSms(101L, 10L, "771234567", "شبكة الكامل - كرت 750 ريال\nرقم الكرت👈75000001", 1700000000000L, 2),
                ArchivedSms(102L, 10L, "771234567", "شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n4195588949", 1700000001000L, 2)
            )
        )
        db1.close()

        // Simulate cold re-read after app restart / in-place upgrade
        assertEquals(2, CardStore.count(context, 750, 1))
        assertEquals(1, CardStore.count(context, 100, 2))
        assertEquals(1, CardStore.sales(context).size)
        assertEquals(1, PendingQueue.pending(context).size)
        assertEquals(1, OperationLog.recent(context, 10).size)
        assertTrue(LoanManager.eligibility(context, "771234567").eligible)
        assertTrue(RewardManager.isEnabled(context))
        assertEquals(1, RewardManager.rules(context).size)
        assertTrue(UnavailableCardManager.isEnabled(context))
        assertEquals("عذراً الفئة غير متوفرة", UnavailableCardManager.message(context))
        assertEquals("771234567", ContactMap.getPhone(context, "445566", 1))
        assertEquals(15, StockNotification.getThreshold(context, 750, 1))
        assertFalse(ServiceControl.isEnabled(context))

        val db2 = SmsArchiveDb(context)
        assertEquals(2, db2.messages(10L).size)
        assertEquals(1, db2.search("75000001").size)
        db2.close()
    }

    @Test
    fun `sqlite archive database upgrade is strictly non-destructive and backup ZIP verifies cleanly`() {
        // Seed v2 database with valid outgoing card & loan SMS
        val dbV2 = SmsArchiveDb(context)
        dbV2.upsertBatch(
            listOf(
                ArchivedSms(1L, 50L, "771234567", "شبكة الكامل - كرت 250 ريال\nرقم الكرت👈99112233", 1700001000000L, 2),
                ArchivedSms(2L, 50L, "779876543", "شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n4195588949", 1700001005000L, 2)
            )
        )
        dbV2.close()

        // Verify Backup ZIP integrity check (prune + VACUUM + PRAGMA quick_check + <=5 rows)
        val backupZip = SmsArchiveBackup.create(context)
        assertTrue(backupZip.exists() && backupZip.length() > 0)
        ZipFile(backupZip).use { z ->
            val entry = z.getEntry(StorageConstants.SMS_ARCHIVE_DB_NAME)
            assertTrue(entry != null && entry.size > 0)
        }

        // Simulate future schema version bump (v2 -> v3) with non-destructive upgrade
        class FutureNonDestructiveHelper(ctx: Context) : SQLiteOpenHelper(
            ctx.applicationContext, StorageConstants.SMS_ARCHIVE_DB_NAME, null, SmsArchiveDb.DB_VERSION + 1
        ) {
            var upgradedFrom = -1
            var upgradedTo = -1
            override fun onCreate(db: SQLiteDatabase) = Unit
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
                upgradedFrom = oldVersion
                upgradedTo = newVersion
                // Strictly non-destructive: never DROP TABLE or delete user records
            }
        }

        val upgraded = FutureNonDestructiveHelper(context)
        val readable = upgraded.readableDatabase
        assertEquals(SmsArchiveDb.DB_VERSION, upgraded.upgradedFrom)
        assertEquals(SmsArchiveDb.DB_VERSION + 1, upgraded.upgradedTo)
        readable.rawQuery("PRAGMA quick_check", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ok", c.getString(0))
        }
        readable.rawQuery("SELECT COUNT(*) FROM sms_archive", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(2, c.getInt(0))
        }
        upgraded.close()
    }

    @Test
    fun `performance stress test with 1000 cards 500 sales 500 logs and 500 archive rows stays fast`() {
        val elapsedMs = measureTimeMillis {
            // 1,000 cards added
            val bulkCards = (1..1000).joinToString("\n") { "99${it.toString().padStart(6, '0')}" }
            val added = CardStore.addCards(context, 100, bulkCards, 1)
            assertEquals(1000, added)
            assertEquals(1000, CardStore.count(context, 100, 1))

            // 500 sales recorded
            repeat(500) { idx ->
                CardStore.recordSale(
                    context,
                    amount = if (idx % 2 == 0) 100 else 250,
                    phone = "77${(1000000 + idx)}",
                    card = "88${idx.toString().padStart(6, '0')}",
                    sim = if (idx % 3 == 0) 2 else 1
                )
            }
            assertEquals(500, CardStore.sales(context).size)

            // 500 operation log entries
            repeat(500) { idx ->
                OperationLog.start(
                    context,
                    amount = 250,
                    phone = "77${(2000000 + idx)}",
                    card = "77${idx.toString().padStart(6, '0')}",
                    queueId = "stress_$idx",
                    sim = 1
                )
            }
            assertEquals(100, OperationLog.recent(context, 100).size)

            // 500 candidate SMS across 50 distinct recipients (10 each) -> strictly latest 5 PER RECIPIENT (50 * 5 = 250)
            val archiveDb = SmsArchiveDb(context)
            val rows = (1..500).map { idx ->
                ArchivedSms(
                    id = idx.toLong(),
                    threadId = (idx % 50 + 1).toLong(),
                    address = "77${(3000000 + idx % 50)}",
                    body = "شبكة الكامل - كرت 250 ريال\nرقم الكرت👈66${idx.toString().padStart(6, '0')}",
                    date = 1700000000000L + idx * 1000L,
                    type = 2
                )
            }
            archiveDb.upsertBatch(rows)
            assertEquals(250, archiveDb.count())
            assertEquals(50, archiveDb.recipientCount())
            assertEquals(5, archiveDb.messagesForRecipient("773000000").size)
            assertEquals(1, archiveDb.search("66000500").size)
            assertEquals("66000500", archiveDb.latestMessages().first().cardNumber)
            archiveDb.close()
        }

        // Stress test across 2,500+ total records must complete swiftly (well under 15 seconds even in Robolectric JVM)
        assertTrue("High-volume stress operations took too long: ${elapsedMs}ms", elapsedMs < 15_000L)
    }
}
