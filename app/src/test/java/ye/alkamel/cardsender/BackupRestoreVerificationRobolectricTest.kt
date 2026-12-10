package ye.alkamel.cardsender

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.viewmodel.DashboardViewModel
import java.io.BufferedOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * End-to-end Robolectric verification of real Backup & Restore across:
 * 1. Native «الكامل-مبيعات» full ZIP round-trip (all files, SharedPreferences, SIM1+SIM2, SQLite archive).
 * 2. Legacy AlKamel v1.21.0 full ZIP automatic migration into isolated StorageConstants stores.
 * 3. Top-level-only legacy ZIP restore (custom SIM1/SIM2 categories, templates, contacts, thresholds).
 * 4. Invalid / corrupt / zip-slip files strictly failing (never returning false Success).
 * 5. Number Map V1 & V2 restore without clobbering SIM2.
 * 6. Immediate DashboardViewModel refresh + dataVersion bump after restore.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupRestoreVerificationRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        wipeAllOperationalData()
        CardStore.initializeFiles(context)
    }

    private fun wipeAllOperationalData() {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        context.deleteDatabase(StorageConstants.SMS_ARCHIVE_DB_NAME)
        val prefsToClear = listOf(
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_ALTERNATE_NUMBERS,
            "${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}1",
            "${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}2",
            StorageConstants.PREF_STOCK_ALERTS,
            StorageConstants.PREF_CATEGORY_PREFIXES_SIM1,
            StorageConstants.PREF_CATEGORY_PREFIXES_SIM2,
            StorageConstants.PREF_SALFNI_SETTINGS,
            StorageConstants.PREF_COLLECT_WIN,
            StorageConstants.PREF_UNAVAILABLE_CARD,
            StorageConstants.PREF_CUSTOM_WALLET_SMS,
            StorageConstants.PREF_SMS_SENT_PARTS,
            StorageConstants.PREF_REWARD_SMS_PARTS,
            StorageConstants.PREF_UNAVAILABLE_SMS_PARTS,
            StorageConstants.PREF_SMS_ARCHIVE_SYNC,
            StorageConstants.PREF_SMS_ARCHIVE_STATUS,
            StorageConstants.PREF_BACKGROUND_NOTICE
        )
        prefsToClear.forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun `native full backup and restore recovers 100 percent of live data while protecting local license`() {
        // Seed local device-bound license & local backup tree URI
        context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE).edit()
            .putString("license_token", "LOCAL-DEVICE-LICENSE-999")
            .commit()
        context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE).edit()
            .putString("backup_tree_uri", "content://local.device/tree/alkamel-sales")
            .commit()

        // Seed full operational dataset across SIM1 & SIM2
        assertTrue(CardStore.addCategory(context, 150, 1))
        assertTrue(CardStore.addCategory(context, 1500, 2))
        assertEquals(2, CardStore.addCards(context, 100, "100111222\n100333444", 1))
        assertEquals(1, CardStore.addCards(context, 150, "150555666", 1))
        assertEquals(2, CardStore.addCards(context, 1500, "150077788\n150099900", 2))

        assertTrue(CardStore.recordSale(context, 100, "771111111", "900100100", 1))
        assertTrue(CardStore.recordSale(context, 1500, "772222222", "900200200", 2))
        val opId = OperationLog.start(context, 100, "771111111", "900100100", "Q-1", 1)
        OperationLog.finish(context, opId, true)

        assertTrue(PendingQueue.enqueue(context, "fp-native-1", 250, "773333333", 1, 1))

        // Loans + SaleCounter
        repeat(10) { SaleCounter.recordConfirmed(context, "774444444") }
        val loanId = LoanManager.createPending(context, "774444444", 1)
        assertNotNull(loanId)
        LoanManager.attachCard(context, loanId!!, "888000111")
        LoanManager.finishRequest(context, loanId, true)
        LoanManager.setServiceEnabled(context, false)

        // Rewards & Unavailable
        RewardManager.setEnabled(context, true)
        assertTrue(RewardManager.saveRule(context, 100, 5, 250))
        UnavailableCardManager.setEnabled(context, true)
        UnavailableCardManager.setMessage(context, "نعتذر، الفئة غير متوفرة حالياً")

        // Alternate numbers + notes (SIM1 & SIM2)
        ContactMap.setPhone(context, "501234", "775555555", 1)
        ContactMap.setPhone(context, "609876", "776666666", 2)
        context.getSharedPreferences("${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}1", Context.MODE_PRIVATE)
            .edit().putString("501234", "بقالة النور").commit()
        context.getSharedPreferences("${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}2", Context.MODE_PRIVATE)
            .edit().putString("609876", "مركز الوفاء").commit()

        // Message templates, Prefixes, Thresholds, Custom Wallets
        context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE).edit()
            .putString("template", "قالب SIM1 - {السعر}")
            .putString("template_sim1", "قالب SIM1 - {السعر}")
            .putString("template_sim2", "قالب SIM2 - {السعر}")
            .commit()
        context.getSharedPreferences(StorageConstants.PREF_CATEGORY_PREFIXES_SIM1, Context.MODE_PRIVATE).edit()
            .putString("100", "10").commit()
        context.getSharedPreferences(StorageConstants.PREF_CATEGORY_PREFIXES_SIM2, Context.MODE_PRIVATE).edit()
            .putString("1500", "15").commit()
        StockNotification.setThreshold(context, 100, 12, 1)
        StockNotification.setThreshold(context, 1500, 7, 2)
        context.getSharedPreferences(StorageConstants.PREF_CUSTOM_WALLET_SMS, Context.MODE_PRIVATE).edit()
            .putString("wallets", """[{"name":"محفظة كاش","sender":"Cash","sample":"حوالة 100"}]""").commit()

        // SMS Archive SQLite DB (matching outgoing card SMS)
        SmsArchiveDb(context).use { db ->
            db.upsertBatch(
                listOf(
                    ArchivedSms(
                        101L,
                        50L,
                        "775555555",
                        "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈4185439672",
                        1730000000000L,
                        2
                    )
                )
            )
        }

        // Create real backup ZIP
        val zipFile = File(context.cacheDir, "native_roundtrip.zip")
        BackupManager.createBackupToFile(context, zipFile)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)

        // Wipe ALL operational data on device (simulating clean install or data loss)
        wipeAllOperationalData()
        assertEquals(0, CardStore.count(context, 100, 1))
        assertEquals(0, CardStore.salesCount(context))
        assertEquals(0, ContactMap.all(context, 1).size)
        assertEquals(0, LoanManager.activeLoans(context).size)

        // Restore!
        val result = BackupManager.restoreBackup(context, Uri.fromFile(zipFile))
        assertTrue("Expected Success but got: $result", result is BackupManager.Result.Success)
        val success = result as BackupManager.Result.Success
        assertFalse(success.migratedFromLegacy)
        assertEquals(5, success.cardsCount)
        assertEquals(2, success.salesCount)
        assertEquals(2, success.contactsCount)
        assertEquals(1, success.loansCount)
        assertTrue(success.operationsCount >= 1)

        // Verify EVERY SINGLE live store matches original data 100%
        assertTrue(CardStore.categories(context, 1).contains(150))
        assertTrue(CardStore.categories(context, 2).contains(1500))
        assertEquals(listOf("100111222", "100333444"), CardStore.cards(context, 100, 1))
        assertEquals(listOf("150555666"), CardStore.cards(context, 150, 1))
        assertEquals(listOf("150077788", "150099900"), CardStore.cards(context, 1500, 2))
        assertEquals(2, CardStore.salesCount(context))
        assertEquals(1, PendingQueue.pending(context).size)
        assertEquals("773333333", PendingQueue.pending(context).first().phone)
        assertEquals(1, LoanManager.activeLoans(context).size)
        assertEquals("774444444", LoanManager.activeLoans(context).first().phone)
        assertFalse(LoanManager.isServiceEnabled(context))
        assertTrue(RewardManager.isEnabled(context))
        assertEquals(1, RewardManager.rules(context).size)
        assertTrue(UnavailableCardManager.isEnabled(context))
        assertEquals("نعتذر، الفئة غير متوفرة حالياً", UnavailableCardManager.message(context))
        assertEquals("775555555", ContactMap.getPhone(context, "501234", 1))
        assertEquals("776666666", ContactMap.getPhone(context, "609876", 2))
        assertEquals(
            "بقالة النور",
            context.getSharedPreferences("${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}1", Context.MODE_PRIVATE)
                .getString("501234", "")
        )
        assertEquals(
            "قالب SIM2 - {السعر}",
            context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
                .getString("template_sim2", "")
        )
        assertEquals(
            "10",
            context.getSharedPreferences(StorageConstants.PREF_CATEGORY_PREFIXES_SIM1, Context.MODE_PRIVATE)
                .getString("100", "")
        )
        assertEquals(
            "15",
            context.getSharedPreferences(StorageConstants.PREF_CATEGORY_PREFIXES_SIM2, Context.MODE_PRIVATE)
                .getString("1500", "")
        )
        assertEquals(12, StockNotification.getThreshold(context, 100, 1))
        assertEquals(7, StockNotification.getThreshold(context, 1500, 2))
        assertTrue(
            context.getSharedPreferences(StorageConstants.PREF_CUSTOM_WALLET_SMS, Context.MODE_PRIVATE)
                .getString("wallets", "")!!.contains("محفظة كاش")
        )
        SmsArchiveDb(context).use { db ->
            val convos = db.latestMessages()
            assertEquals(1, convos.size)
            assertEquals("4185439672", convos.first().cardNumber)
            assertEquals(100, convos.first().amount)
        }

        // Verify local device-bound license & local backup tree URI were NOT overwritten
        assertEquals(
            "LOCAL-DEVICE-LICENSE-999",
            context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
                .getString("license_token", null)
        )
        assertEquals(
            "content://local.device/tree/alkamel-sales",
            context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
                .getString("backup_tree_uri", null)
        )
    }

    @Test
    fun `legacy v1_21_0 backup zip migrates files prefs and sqlite archive cleanly without wiping data`() {
        // Local license MUST survive even though legacy ZIP contains license.xml
        context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE).edit()
            .putString("license_token", "KEEP-MY-NEW-APP-LICENSE")
            .commit()

        // Create a real legacy SQLite archive DB file to embed inside appdata/databases/alkamel_sms_archive_v121.db
        val legacyDbFile = File(context.cacheDir, "alkamel_sms_archive_v121.db").apply { delete() }
        val legacySql = SQLiteDatabase.openOrCreateDatabase(legacyDbFile, null)
        try {
            legacySql.execSQL(
                "CREATE TABLE sms_archive(id INTEGER PRIMARY KEY, thread_id INTEGER NOT NULL, address TEXT NOT NULL, body TEXT NOT NULL, date INTEGER NOT NULL, type INTEGER NOT NULL)"
            )
            legacySql.execSQL(
                "INSERT INTO sms_archive(id, thread_id, address, body, date, type) VALUES (6, 2, 'Jaib', 'حوالة غير مطابقة يجب حذفها', 1730000050000, 1)"
            )
            legacySql.execSQL(
                "INSERT INTO sms_archive(id, thread_id, address, body, date, type) VALUES (7, 3, '770112233', 'شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n4195588949', 1730000100000, 2)"
            )
            legacySql.version = 1
        } finally {
            legacySql.close()
        }

        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val legacyZip = File(context.cacheDir, "legacy_v121_backup.zip")
        ZipOutputStream(BufferedOutputStream(legacyZip.outputStream())).use { zip ->
            fun putText(entryName: String, content: String) {
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            // Top-level legacy entries
            putText("cards/sim1/100.txt", "111000111\n111000222\n")
            putText("cards/sim2/250.txt", "250999888\n")
            putText("cards/sim1/sales.csv", "time,amount,phone,card,sim\n$nowStr,100,777123456,555000111,1\n")
            putText("operations.log", "OP-1|$nowStr|SUCCESS|100|777123456|555000111||Q1|1\n")

            // Complete legacy appdata/files/ (this used to WIPE alkamel_sales_cards/!)
            putText("appdata/files/cards/sim1/100.txt", "111000111\n111000222\n")
            putText("appdata/files/cards/sim2/250.txt", "250999888\n")
            putText("appdata/files/cards/sim1/sales.csv", "time,amount,phone,card,sim\n$nowStr,100,777123456,555000111,1\n")
            putText("appdata/files/operations.log", "OP-1|$nowStr|SUCCESS|100|777123456|555000111||Q1|1\n")
            putText("appdata/files/pending_sales.queue", "PQ-1|$nowStr|fp-legacy|200|778000111|1|1||false|QUEUED|false|200\n")
            putText("appdata/files/loans_v121.csv", "LN-1|779111222|333444555|1|$nowStr|ACTIVE|\n")

            // Complete legacy appdata/shared_prefs/ (this used to WIPE alkamel_sales_* prefs!)
            putText(
                "appdata/shared_prefs/card_categories.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <set name="categories_sim1"><string>100</string><string>350</string></set>
                    <set name="categories_sim2"><string>250</string></set>
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/alternate_numbers.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="map_sim1_441122">770112233</string>
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/alternate_numbers_notes_sim1.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="441122">عميل جيب قديم</string>
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/message_settings.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="template_sim1">رسالة قديمة {السعر}</string>
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/stock_alert_settings.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <int name="threshold_sim1_100" value="33" />
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/card_category_prefixes_sim1.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="100">111</string>
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/salfni_service_settings.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <boolean name="service_enabled" value="false" />
                </map>""".trimIndent()
            )
            putText(
                "appdata/shared_prefs/unavailable_card_service.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <boolean name="enabled" value="true" />
                    <string name="message">رسالة اعتذار من 1.21</string>
                </map>""".trimIndent()
            )
            // Legacy license.xml MUST be ignored!
            putText(
                "appdata/shared_prefs/license.xml",
                """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="license_token">OLD-DEVICE-STOLEN-LICENSE</string>
                </map>""".trimIndent()
            )

            // Legacy SMS Archive DB
            zip.putNextEntry(ZipEntry("appdata/databases/alkamel_sms_archive_v121.db"))
            legacyDbFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }

        val result = BackupManager.restoreBackup(context, Uri.fromFile(legacyZip))
        assertTrue("Expected Success on legacy ZIP but got: $result", result is BackupManager.Result.Success)
        val success = result as BackupManager.Result.Success
        assertTrue(success.migratedFromLegacy)
        assertEquals(3, success.cardsCount)
        assertEquals(1, success.salesCount)
        assertEquals(1, success.contactsCount)
        assertEquals(1, success.loansCount)
        assertEquals(1, success.operationsCount)

        // Ensure NO legacy files directory was created/left in filesDir
        assertFalse(File(context.filesDir, "cards").exists())
        assertTrue(File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).isDirectory)

        // Verify ALL migrated data is immediately readable by «الكامل-مبيعات» managers
        assertTrue(CardStore.categories(context, 1).containsAll(listOf(100, 350)))
        assertEquals(listOf("111000111", "111000222"), CardStore.cards(context, 100, 1))
        assertEquals(listOf("250999888"), CardStore.cards(context, 250, 2))
        assertEquals(1, CardStore.salesCount(context))
        assertEquals("555000111", CardStore.sales(context).first().card)
        assertEquals(1, PendingQueue.pending(context).size)
        assertEquals("778000111", PendingQueue.pending(context).first().phone)
        assertEquals(1, LoanManager.activeLoans(context).size)
        assertEquals("779111222", LoanManager.activeLoans(context).first().phone)
        assertFalse(LoanManager.isServiceEnabled(context))
        assertEquals("770112233", ContactMap.getPhone(context, "441122", 1))
        assertEquals(
            "عميل جيب قديم",
            context.getSharedPreferences("${StorageConstants.PREF_ALTERNATE_NOTES_PREFIX}1", Context.MODE_PRIVATE)
                .getString("441122", "")
        )
        assertEquals(
            "رسالة قديمة {السعر}",
            context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
                .getString("template_sim1", "")
        )
        assertEquals(33, StockNotification.getThreshold(context, 100, 1))
        assertEquals(
            "111",
            context.getSharedPreferences(StorageConstants.PREF_CATEGORY_PREFIXES_SIM1, Context.MODE_PRIVATE)
                .getString("100", "")
        )
        assertTrue(UnavailableCardManager.isEnabled(context))
        assertEquals("رسالة اعتذار من 1.21", UnavailableCardManager.message(context))

        SmsArchiveDb(context).use { db ->
            val convos = db.latestMessages()
            assertEquals(1, convos.size)
            assertEquals("4195588949", convos.first().cardNumber)
            assertTrue(convos.first().isLoan)
            assertEquals(100, convos.first().amount)
        }

        // Verify local device license stayed 100% untouched!
        assertEquals(
            "KEEP-MY-NEW-APP-LICENSE",
            context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
                .getString("license_token", null)
        )
    }

    @Test
    fun `top-level-only backup without appdata updates SIM1 and SIM2 categories and contacts cleanly`() {
        val topLevelZip = File(context.cacheDir, "top_level_only.zip")
        val tmplB64 = Base64.encodeToString("قالب قديم {السعر}".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val altB64 = Base64.encodeToString("998877".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val phoneB64 = Base64.encodeToString("771234567".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        ZipOutputStream(BufferedOutputStream(topLevelZip.outputStream())).use { zip ->
            fun putText(entryName: String, content: String) {
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putText("cards/sim1/350.txt", "350111222\n350333444\n")
            putText("cards/sim2/750.txt", "750999888\n")
            putText("settings.txt", "stock_alert_threshold_350=15\nstock_alert_threshold_sim2_750=9\n")
            putText("app_settings.txt", "template_b64=$tmplB64\nmap_b64=$altB64|$phoneB64\n")
        }

        val result = BackupManager.restoreBackup(context, Uri.fromFile(topLevelZip))
        assertTrue("Expected Success but got: $result", result is BackupManager.Result.Success)
        val success = result as BackupManager.Result.Success
        assertEquals(3, success.cardsCount)
        assertEquals(1, success.contactsCount)

        assertTrue(CardStore.categories(context, 1).contains(350))
        assertTrue(CardStore.categories(context, 2).contains(750))
        assertEquals(2, CardStore.count(context, 350, 1))
        assertEquals(1, CardStore.count(context, 750, 2))
        assertEquals("771234567", ContactMap.getPhone(context, "998877", 1))
        assertEquals(15, StockNotification.getThreshold(context, 350, 1))
        assertEquals(9, StockNotification.getThreshold(context, 750, 2))
        assertEquals(
            "قالب قديم {السعر}",
            context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
                .getString("template_sim1", "")
        )
    }

    @Test
    fun `invalid and unrelated files strictly return Error and never fake Success`() {
        // 1. Plain non-ZIP text file
        val badText = File(context.cacheDir, "not_a_zip.txt").apply { writeText("hello world") }
        assertTrue(BackupManager.restoreBackup(context, Uri.fromFile(badText)) is BackupManager.Result.Error)

        // 2. Valid ZIP containing unrelated files only
        val unrelatedZip = File(context.cacheDir, "unrelated.zip")
        ZipOutputStream(BufferedOutputStream(unrelatedZip.outputStream())).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("nothing relevant".toByteArray())
            zip.closeEntry()
        }
        assertTrue(BackupManager.restoreBackup(context, Uri.fromFile(unrelatedZip)) is BackupManager.Result.Error)

        // 3. Zip-slip traversal attempt
        val slipZip = File(context.cacheDir, "slip.zip")
        ZipOutputStream(BufferedOutputStream(slipZip.outputStream())).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
        }
        assertTrue(BackupManager.restoreBackup(context, Uri.fromFile(slipZip)) is BackupManager.Result.Error)
    }

    @Test
    fun `number map V1 restore preserves SIM2 while V2 restores both SIM1 and SIM2`() {
        ContactMap.setPhone(context, "222222", "772000000", 2)

        val alt1 = Base64.encodeToString("111111".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val phone1 = Base64.encodeToString("771000000".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val v1File = File(context.cacheDir, "map_v1.txt").apply {
            writeText("NUMBER_JAIB_BACKUP_V1\n$alt1|$phone1\n")
        }
        assertTrue(BackupManager.restoreNumberMapBackup(context, Uri.fromFile(v1File)))
        assertEquals("771000000", ContactMap.getPhone(context, "111111", 1))
        assertEquals("772000000", ContactMap.getPhone(context, "222222", 2))

        val alt2 = Base64.encodeToString("333333".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val phone2 = Base64.encodeToString("773000000".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val v2File = File(context.cacheDir, "map_v2.txt").apply {
            writeText("NUMBER_JAIB_BACKUP_V2\n1|$alt1|$phone1\n2|$alt2|$phone2\n")
        }
        assertTrue(BackupManager.restoreNumberMapBackup(context, Uri.fromFile(v2File)))
        assertEquals("771000000", ContactMap.getPhone(context, "111111", 1))
        assertEquals("773000000", ContactMap.getPhone(context, "333333", 2))
        assertEquals(null, ContactMap.getPhone(context, "222222", 2))
    }

    @Test
    fun `dashboard viewModel immediately refreshes live metrics and dataVersion after restore`() {
        // Seed & export backup
        CardStore.addCards(context, 100, "555111001\n555111002\n555111003", 1)
        CardStore.addCards(context, 250, "555222001", 2)
        CardStore.recordSale(context, 100, "771234567", "555999001", 1)
        ContactMap.setPhone(context, "800123", "771234567", 1)
        val zipFile = File(context.cacheDir, "vm_refresh_backup.zip")
        BackupManager.createBackupToFile(context, zipFile)

        // Wipe and create ViewModel on empty state
        wipeAllOperationalData()
        CardStore.initializeFiles(context)
        val vm = DashboardViewModel(app)
        val initDeadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.dataVersion == 0 && System.currentTimeMillis() < initDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(30)
        }
        val beforeVersion = vm.uiState.value.dataVersion
        assertEquals(0, vm.uiState.value.visibleStock)
        assertEquals(0, vm.uiState.value.totalSalesCountAll)

        // Restore backup and trigger onDataChanged -> vm.refresh(force = true)
        val res = BackupManager.restoreBackup(context, Uri.fromFile(zipFile))
        assertTrue(res is BackupManager.Result.Success)
        vm.refresh(force = true)

        // Pump main looper so Dispatchers.Main coroutine publishes refreshed snapshot
        val deadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.dataVersion <= beforeVersion && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(30)
        }
        val state = vm.uiState.value
        assertTrue("dataVersion should increment after restore", state.dataVersion > beforeVersion)
        assertEquals(3, state.stockSim1)
        assertEquals(1, state.stockSim2)
        assertEquals(4, state.visibleStock)
        assertEquals(1, state.totalSalesCountAll)
        assertEquals(1, state.mappedContactsCount)
    }
}
