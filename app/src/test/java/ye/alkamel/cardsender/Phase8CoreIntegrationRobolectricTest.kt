package ye.alkamel.cardsender

import android.content.Context
import android.net.Uri
import android.util.Base64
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
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Phase 8 End-to-End Integration & Parity Tests for «الكامل-مبيعات».
 * Verifies real storage, CRUD, duplicate protection, Arabic & digit search,
 * calculations parity, backup/restore, SQLite SMS Archive, and isolation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase8CoreIntegrationRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
    }

    @Test
    fun `inventory add duplicate protection move and delete persist accurately`() {
        // Add custom category
        assertTrue(CardStore.addCategory(context, 300, 1))
        assertFalse(CardStore.addCategory(context, 300, 1)) // no duplicate category
        assertTrue(CardStore.categories(context, 1).contains(300))

        // Add cards (with duplicates and invalid lines filtered)
        val added = CardStore.addCards(
            context,
            250,
            "41000001\n41000002\n41000002\ninvalid_abc\n41000003\n41000004",
            1
        )
        assertEquals(4, added)
        assertEquals(4, CardStore.count(context, 250, 1))

        // Re-adding already stored card across SIM2 is blocked globally
        assertEquals(0, CardStore.addCards(context, 250, "41000001", 2))

        // Single delete removes exact card
        assertTrue(CardStore.deleteCard(context, 250, "41000002", 1))
        assertEquals(listOf("41000001", "41000003", "41000004"), CardStore.cards(context, 250, 1))

        // Move between SIM1 and SIM2 atomically
        val moved = CardStore.moveCardsBetween(context, 250, 100, "41000003", 1, 2)
        assertEquals(1, moved)
        assertEquals(listOf("41000001", "41000004"), CardStore.cards(context, 250, 1))
        assertEquals(listOf("41000003"), CardStore.cards(context, 100, 2))

        // Remove first N cards
        assertEquals(1, CardStore.removeFirstCards(context, 250, 1, 1))
        assertEquals(listOf("41000004"), CardStore.cards(context, 250, 1))

        // Bulk delete
        assertEquals(1, CardStore.deleteCards(context, 250, setOf("41000004"), 1))
        assertEquals(0, CardStore.count(context, 250, 1))
    }

    @Test
    fun `card allocation ledger prevents duplicate delivery and records single sale`() {
        assertEquals(1, CardStore.addCards(context, 100, "10998877", 1))
        val allocated = CardStore.takeFirstCard(context, 100, 1)
        assertEquals("10998877", allocated)
        assertEquals(0, CardStore.count(context, 100, 1))

        // Allocated card cannot be returned to stock or re-added
        CardStore.returnCard(context, 100, "10998877", 1)
        assertEquals(0, CardStore.count(context, 100, 1))
        assertEquals(0, CardStore.addCards(context, 100, "10998877", 1))

        // Record sale once; duplicate sale for same card is blocked
        assertTrue(CardStore.recordSale(context, 100, "777123456", "10998877", 1))
        assertFalse(CardStore.recordSale(context, 100, "777123456", "10998877", 1))
        val sales = CardStore.sales(context, 1)
        assertEquals(1, sales.size)
        assertEquals("10998877", sales.first().card)
        assertEquals(100, sales.first().amount)
    }

    @Test
    fun `loan eligibility lifecycle settlement and closed history cleanup match original rules`() {
        val phone = "771234567"
        assertFalse(LoanManager.eligibility(context, phone).eligible)

        // Record 9 confirmed purchases -> still ineligible
        repeat(9) { SaleCounter.recordConfirmed(context, phone) }
        assertFalse(LoanManager.eligibility(context, phone).eligible)

        // 10th confirmed purchase -> eligible
        SaleCounter.recordConfirmed(context, phone)
        assertTrue(LoanManager.eligibility(context, phone).eligible)

        // Create pending -> attach card -> finish ACTIVE
        val loanId = LoanManager.createPending(context, phone, 1)
        assertNotNull(loanId)
        assertTrue(LoanManager.attachCard(context, loanId!!, "100112233"))
        LoanManager.finishRequest(context, loanId, success = true)
        assertNotNull(LoanManager.active(context, phone))
        // While ACTIVE, customer is not eligible for a second loan
        assertFalse(LoanManager.eligibility(context, phone).eligible)

        // Closed history cleanup never deletes ACTIVE loans
        assertEquals(0, LoanManager.deleteClosedHistoryPhones(context, setOf(phone)))
        assertEquals(1, LoanManager.activeLoans(context).size)

        // Manual repayment closes loan and restores lifetime eligibility (count remains 10)
        assertTrue(LoanManager.markPaid(context, phone))
        assertNull(LoanManager.active(context, phone))
        assertTrue(LoanManager.eligibility(context, phone).eligible)

        // Now closed history cleanup removes PAID record
        assertEquals(1, LoanManager.deleteClosedHistoryPhones(context, setOf(phone)))
    }

    @Test
    fun `collect and win rewards tracks purchases reserves gift resets counter and cleans history`() {
        RewardManager.setEnabled(context, true)
        assertTrue(RewardManager.saveRule(context, 250, 2, 100))
        // Updating rule for same purchaseAmount replaces instead of duplicating
        assertTrue(RewardManager.saveRule(context, 250, 2, 100))
        assertEquals(1, RewardManager.rules(context).size)

        assertEquals(1, CardStore.addCards(context, 100, "99001122", 1))
        val phone = "772223344"

        assertNull(RewardManager.recordPurchase(context, phone, 250, 1, 1))
        assertEquals(1, RewardManager.count(context, phone, 250))

        val gift = RewardManager.recordPurchase(context, phone, 250, 1, 1)
        assertNotNull(gift)
        assertEquals("99001122", gift!!.card)

        // Confirm gift sent -> counter resets to 0 and history contains 1 row
        RewardManager.finishGift(context, gift.id, success = true)
        assertEquals(0, RewardManager.count(context, phone, 250))
        assertEquals(1, RewardManager.history(context).size)

        // Delete history preserves rules
        assertEquals(1, RewardManager.deleteHistoryPhones(context, setOf(phone)))
        assertEquals(0, RewardManager.history(context).size)
        assertEquals(1, RewardManager.rules(context).size)

        RewardManager.deleteRule(context, "R-250")
        assertTrue(RewardManager.rules(context).isEmpty())
    }

    @Test
    fun `unavailable card notice enforces under 500 rule and one time per customer`() {
        UnavailableCardManager.setEnabled(context, true)
        UnavailableCardManager.setMessage(context, "نعتذر، الفئة غير متوفرة حالياً.")
        assertEquals("نعتذر، الفئة غير متوفرة حالياً.", UnavailableCardManager.message(context))

        // Amount >= 500 is rejected
        assertNull(UnavailableCardManager.reserve(context, "773334455", 500, 1, 1, 500))

        // Amount < 500 is reserved once
        val notice = UnavailableCardManager.reserve(context, "773334455", 250, 1, 1, 250)
        assertNotNull(notice)
        // Duplicate reserve while pending is blocked
        assertNull(UnavailableCardManager.reserve(context, "773334455", 250, 1, 1, 250))

        UnavailableCardManager.finish(context, notice!!.id, success = true)
        assertEquals(1, UnavailableCardManager.sentCount(context))
        assertEquals(1, UnavailableCardManager.history(context).size)
        // Second notice to same phone is blocked permanently
        assertNull(UnavailableCardManager.reserve(context, "773334455", 100, 1, 1, 100))
    }

    @Test
    fun `pending queue maintenance mode review retry and operation log work seamlessly`() {
        ServiceControl.setEnabled(context, false)
        assertFalse(ServiceControl.isEnabled(context))

        assertTrue(PendingQueue.enqueue(context, "fp_1", 250, "774445566", 1, 1))
        assertFalse(PendingQueue.enqueue(context, "fp_1", 250, "774445566", 1, 1)) // dedup by fingerprint
        val queued = PendingQueue.pending(context).single()

        // While maintenance is active and not allowed, nextForProcessing returns null
        assertNull(PendingQueue.nextForProcessing(context, servicesEnabled = false))

        // Allowing the specific item unlocks it even in maintenance mode
        PendingQueue.allow(context, queued.id)
        assertEquals(queued.id, PendingQueue.nextForProcessing(context, servicesEnabled = false)?.id)

        // Processing -> Review -> Manual Retry
        assertTrue(PendingQueue.markProcessing(context, queued.id))
        val opId = OperationLog.start(context, 250, "774445566", "41009988", queued.id, 1)
        assertEquals(1, OperationLog.pending(context).size)

        assertTrue(PendingQueue.markForReview(context, queued.id, "فشل الشبكة"))
        OperationLog.markQueueReview(context, queued.id, "فشل الشبكة")
        assertEquals("REVIEW", PendingQueue.pending(context).single().state)
        assertEquals("REVIEW", OperationLog.recent(context).first { it.id == opId }.status)

        assertTrue(PendingQueue.retryAfterReview(context, queued.id))
        assertEquals("RETRYABLE", PendingQueue.pending(context).single().state)

        PendingQueue.remove(context, queued.id)
        assertTrue(PendingQueue.pending(context).isEmpty())
    }

    @Test
    fun `contact map stock alerts sms archive sqlite and backup restore preserve license`() {
        // Alternate numbers per SIM
        ContactMap.setPhone(context, "123456", "775556677", 1)
        ContactMap.setPhone(context, "654321", "778889900", 2)
        assertEquals("775556677", ContactMap.getPhone(context, "123456", 1))
        assertEquals("778889900", ContactMap.getPhone(context, "654321", 2))

        // Stock alerts thresholds
        StockNotification.setThreshold(context, 250, 15, 1)
        assertEquals(15, StockNotification.getThreshold(context, 250, 1))

        // SMS Archive SQLite insert (outgoing card & loan messages only, capped at latest 5)
        val db = SmsArchiveDb(context)
        db.upsertBatch(
            listOf(
                ArchivedSms(1L, 10L, "775556677", "شبكة الكامل - كرت 250 ريال\nرقم الكرت👈4185439672", 1_700_000_000_000L, 2),
                ArchivedSms(2L, 20L, "771112233", "شبكة الكامل - سلفة 100 ريال - رقم الكرت👇\n4195588949", 1_700_000_050_000L, 2)
            )
        )
        assertEquals(2, db.latestMessages().size)
        assertEquals(1, db.search("4185439672").size)
        assertEquals(1, db.search("سلفة").size)
        assertEquals(1, db.messages(10L, "250").size)
        db.close()

        // Number-map backup restore
        val mapFile = File(context.cacheDir, "test_map.txt")
        val altB64 = Base64.encodeToString("998877".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val phoneB64 = Base64.encodeToString("771112233".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        mapFile.writeText("NUMBER_JAIB_BACKUP_V1\n$altB64|$phoneB64\n")
        assertTrue(BackupManager.restoreNumberMapBackup(context, Uri.fromFile(mapFile)))
        assertEquals("771112233", ContactMap.getPhone(context, "998877", 1))

        // Full ZIP restore preserves device-bound license
        val licensePrefs = context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
        licensePrefs.edit().putString("sentinel", "KEEP_DEVICE_LICENSE").commit()

        val zipFile = File(context.cacheDir, "test_backup.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("cards/sim1/250.txt"))
            zos.write("55001122\n55001123\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("settings.txt"))
            zos.write("stock_alert_threshold_250=30\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val restoreRes = BackupManager.restoreBackup(context, Uri.fromFile(zipFile))
        assertTrue(restoreRes is BackupManager.Result.Success)
        assertEquals(listOf("55001122", "55001123"), CardStore.cards(context, 250, 1))
        assertEquals(30, StockNotification.getThreshold(context, 250, 1))
        assertEquals("KEEP_DEVICE_LICENSE", licensePrefs.getString("sentinel", null))
    }
}
