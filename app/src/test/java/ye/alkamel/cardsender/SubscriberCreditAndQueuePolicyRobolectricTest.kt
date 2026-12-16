package ye.alkamel.cardsender

import android.app.Activity
import android.app.Application
import android.content.Context
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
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
import org.robolectric.shadows.ShadowSmsManager
import org.robolectric.shadows.ShadowSubscriptionManager

/**
 * Verifies the strict subscriber credit, queue ignore, pending-transfer, and automatic SIM 1
 * settlement rules across both the classic SMS queue (`PendingQueue` / `CardQueueProcessor`)
 * and `WalletTransferEngine`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SubscriberCreditAndQueuePolicyRobolectricTest {

    private lateinit var context: Context

    private val walletSample = "استلمت 100.00\nمن خالد محمد\nرصيدك5000.00 ر.ي"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearAppState()
        configureDualSimsWithSim2Default()
        ServiceControl.setEnabled(context, true)
        UnavailableCardManager.setEnabled(context, false)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCategory(context, 200, SimRouting.SIM1)
    }

    @After
    fun tearDown() {
        WalletSmsSender.transport = DefaultWalletSmsTransport
        clearAppState()
    }

    private fun clearAppState() {
        context.filesDir?.listFiles()?.forEach { it.deleteRecursively() }
        context.deleteDatabase("auto_wallet_transfers.db")
        listOf(
            "alkamel_settings",
            "alkamel_sim_routing",
            "alkamel_dedup",
            "alkamel_sms_sent_parts",
            "alkamel_unavailable_card",
            "alkamel_salafni_templates",
            "alkamel_sms_templates",
            "alkamel_sale_counter",
            "alkamel_notifications"
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
    }

    private fun configureDualSimsWithSim2Default() {
        val app = context as Application
        val subMgr = context.getSystemService(SubscriptionManager::class.java)
        val shadowSubMgr = Shadows.shadowOf(subMgr)
        val sim1 = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("YemenMobile SIM1")
            .buildSubscriptionInfo()
        val sim2 = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(22)
            .setSimSlotIndex(1)
            .setDisplayName("YOU SIM2")
            .buildSubscriptionInfo()
        shadowSubMgr.setActiveSubscriptionInfoList(listOf<SubscriptionInfo>(sim1, sim2))
        // Even if system default SMS SIM is SIM 2, all automatic sends must still use SIM 1 (subId=11).
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        Shadows.shadowOf(app).grantPermissions(
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.READ_PHONE_STATE
        )
        clearSentSms(11)
        clearSentSms(22)
    }

    private fun clearSentSms(subId: Int) {
        val sm = SmsManager.getSmsManagerForSubscriptionId(subId)
        val shadow: ShadowSmsManager = Shadows.shadowOf(sm)
        shadow.clearLastSentTextMessageParams()
        shadow.clearLastSentMultipartTextMessageParams()
    }

    private fun lastSentSms(subId: Int): String? {
        val sm = SmsManager.getSmsManagerForSubscriptionId(subId)
        val shadow: ShadowSmsManager = Shadows.shadowOf(sm)
        shadow.lastSentMultipartTextMessageParams?.let { params ->
            return params.parts.joinToString("")
        }
        return shadow.lastSentTextMessageParams?.text
    }

    @Test
    fun `unprocessed pending transfer remains in queue with zero credit and zero sales`() {
        val phone = "771001100"
        CardStore.addCards(context, 100, "100111", SimRouting.SIM1)
        ServiceControl.setEnabled(context, false)

        assertTrue(PendingQueue.enqueue(context, "fp_pending_paused", 100, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        val pending = PendingQueue.pending(context)
        assertEquals("Unprocessed transfer must stay pending in queue", 1, pending.size)
        assertEquals("QUEUED", pending.single().state)
        assertEquals("Pending transfer must NEVER add subscriber credit", 0, SubscriberCreditManager.balance(context, phone))
        assertEquals("Pending transfer must NEVER record a sale", 0, CardStore.sales(context).size)
        assertEquals("Stock must remain untouched", 1, CardStore.count(context, 100, SimRouting.SIM1))
        assertNull(lastSentSms(11))
        assertNull(lastSentSms(22))
    }

    @Test
    fun `ignoring a queued transfer removes it marks dedup and adds zero credit and zero sales`() {
        val phone = "771002200"
        CardStore.addCards(context, 100, "100222", SimRouting.SIM1)
        ServiceControl.setEnabled(context, false)

        // Enqueue both a standard amount (100) and a partial amount (50) while paused, then ignore both.
        assertTrue(PendingQueue.enqueue(context, "fp_ignore_100", 100, phone, SimRouting.SIM1, 11))
        assertTrue(PendingQueue.enqueue(context, "fp_ignore_50", 50, phone, SimRouting.SIM1, 11))
        val queued = PendingQueue.pending(context)
        assertEquals(2, queued.size)

        queued.forEach { item ->
            val ignored = PendingQueue.ignore(context, item.id)
            assertNotNull(ignored)
            assertTrue("Ignored fingerprint must be marked processed to stop re-import", SmsDedup.wasProcessed(context, item.fingerprint))
        }

        assertTrue("Queue must be empty after ignore", PendingQueue.pending(context).isEmpty())
        assertEquals("Ignoring a transfer must NEVER add subscriber credit", 0, SubscriberCreditManager.balance(context, phone))
        assertEquals("Ignoring a transfer must NEVER record a sale", 0, CardStore.sales(context).size)
        assertEquals("Stock must remain untouched after ignore", 1, CardStore.count(context, 100, SimRouting.SIM1))
        assertNull(lastSentSms(11))
        assertNull(lastSentSms(22))
    }

    @Test
    fun `successful normal card sale records sold card via SIM 1 and adds zero subscriber credit`() {
        val phone = "771003300"
        CardStore.addCards(context, 100, "100333", SimRouting.SIM1)

        assertTrue(PendingQueue.enqueue(context, "fp_exact_sale_100", 100, phone, 2, 22))
        CardQueueProcessor.processNow(context)

        val sim1Text = lastSentSms(11)
        assertNotNull("Card must be sent via SIM 1 even if queued with SIM 2", sim1Text)
        assertTrue(sim1Text!!.contains("100333"))
        assertNull("SIM 2 must NEVER be used", lastSentSms(22))

        val inFlight = PendingQueue.pending(context).single()
        SmsSentReceiver().handleSentCallback(context, inFlight.id, 0, 1, Activity.RESULT_OK)

        assertEquals("Normal successful card sale must add ZERO credit", 0, SubscriberCreditManager.balance(context, phone))
        assertEquals("Sold card must be recorded in sales", 1, CardStore.sales(context).size)
        assertEquals("100333", CardStore.sales(context).single().card)
        assertEquals(0, CardStore.count(context, 100, SimRouting.SIM1))
        assertTrue(PendingQueue.pending(context).isEmpty())
    }

    @Test
    fun `partial credit 50 plus subsequent transfer 80 auto-sends covered 100 card via SIM 1 and keeps 30 credit`() {
        val phone = "771004400"
        CardStore.addCards(context, 100, "100444", SimRouting.SIM1)
        CardStore.addCards(context, 200, "200444", SimRouting.SIM1)

        // Step 1: 50 < lowest category 100 -> saved as 50 subscriber credit, no card sent
        assertTrue(PendingQueue.enqueue(context, "fp_part_50", 50, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertTrue(PendingQueue.pending(context).isEmpty())
        assertEquals(0, CardStore.sales(context).size)
        assertNull(lastSentSms(11))
        assertNull(lastSentSms(22))

        // Step 2: Subsequent 80 -> combined 50 + 80 = 130 >= 100 -> sends 100 card via SIM 1 and updates credit to 30
        assertTrue(PendingQueue.enqueue(context, "fp_next_80", 80, phone, 2, 22))
        CardQueueProcessor.processNow(context)

        val sim1Sms = lastSentSms(11)
        assertNotNull("Auto-settlement must send covered 100 card via SIM 1", sim1Sms)
        assertTrue("SMS must contain 100-riyal card 100444: $sim1Sms", sim1Sms!!.contains("100444"))
        assertTrue("SMS must note remaining 30 riyal credit: $sim1Sms", sim1Sms.contains("30"))
        assertNull("SIM 2 must NEVER be used for credit auto-settlement", lastSentSms(22))
        assertEquals("Remaining credit must be updated to 30", 30, SubscriberCreditManager.balance(context, phone))

        val inFlight = PendingQueue.pending(context).single()
        SmsSentReceiver().handleSentCallback(context, inFlight.id, 0, 1, Activity.RESULT_OK)

        assertTrue(PendingQueue.pending(context).isEmpty())
        assertEquals("100 card must be withdrawn from stock", 0, CardStore.count(context, 100, SimRouting.SIM1))
        assertEquals("200 card must remain untouched", 1, CardStore.count(context, 200, SimRouting.SIM1))
        assertEquals("100 card must be recorded as sold", 1, CardStore.sales(context).size)
        assertEquals("100444", CardStore.sales(context).single().card)
        val completedOp = OperationLog.recent(context, 10).firstOrNull { it.queueId == inFlight.id }
        assertNotNull(completedOp)
        assertEquals("SUCCESS", completedOp!!.status)
        assertTrue("Operation log must mention 30 remaining credit: ${completedOp.error}", completedOp.error.contains("30"))
    }

    @Test
    fun `WalletTransferEngine combines 50 credit plus 80 transfer into 100 card via SIM 1 leaving 30 credit`() {
        val phone = "771005500"
        CardStore.addCards(context, 100, "100555", SimRouting.SIM1)
        CardStore.addCards(context, 200, "200555", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val walletId = db.insertWallet("جيب", "JAIB", walletSample, enabled = true)
            db.insertSubscriber(walletId, "خالد محمد", phone, walletSample)
        }

        val sent = mutableListOf<Triple<String, String, Int>>()
        WalletSmsSender.transport = object : WalletSmsTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                operationUid: String
            ): CardSendResult {
                sent.add(Triple(phone, message, subscriptionId))
                return CardSendResult(true)
            }
        }

        // Step 1: 50 wallet transfer (< 100 lowest in-stock) -> saved as 50 credit
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "JAIB",
                displayOriginating = "JAIB",
                rawBody = "استلمت 50.00\nمن خالد محمد\nرصيدك5050.00 ر.ي",
                smsTimestamp = 1_780_000_000_000L,
                sim = 2,
                subscriptionId = 22
            )
        )
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertTrue(sent.isEmpty())

        // Step 2: 80 wallet transfer -> 50 + 80 = 130 -> dispenses 100 card via SIM 1 (subId=11) + keeps 30 credit
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "JAIB",
                displayOriginating = "JAIB",
                rawBody = "استلمت 80.00\nمن خالد محمد\nرصيدك5130.00 ر.ي",
                smsTimestamp = 1_780_000_060_000L,
                sim = 2,
                subscriptionId = 22
            )
        )
        assertEquals(1, sent.size)
        assertEquals(phone, sent[0].first)
        assertEquals("Wallet auto-settlement must send strictly via SIM 1 (subId=11)", 11, sent[0].third)
        assertTrue("Dispatched SMS must include card 100555: ${sent[0].second}", sent[0].second.contains("100555"))
        assertEquals("Remaining credit must be updated to 30", 30, SubscriberCreditManager.balance(context, phone))
        assertFalse("100555 must be locked/allocated", CardStore.count(context, 100, SimRouting.SIM1) > 1)
    }

    @Test
    fun `maintenance mode ignore permanently discards item with zero credit even after services resume`() {
        val ignoredPhone = "771006600"
        val activePhone = "771007700"
        CardStore.addCards(context, 100, "100666\n100777", SimRouting.SIM1)

        // Enable Maintenance Mode (services paused)
        ServiceControl.setEnabled(context, false)

        // Two transfers arrive while in Maintenance Mode: a 50 partial transfer and a 100 standard transfer
        assertTrue(PendingQueue.enqueue(context, "fp_maint_ignore_50", 50, ignoredPhone, SimRouting.SIM1, 11))
        assertTrue(PendingQueue.enqueue(context, "fp_maint_keep_100", 100, activePhone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        // Both remain pending with ZERO credit and ZERO sales
        assertEquals(2, PendingQueue.pending(context).size)
        assertEquals(0, SubscriberCreditManager.balance(context, ignoredPhone))
        assertEquals(0, SubscriberCreditManager.balance(context, activePhone))
        assertEquals(0, CardStore.sales(context).size)

        // Operator taps «تجاهل» on the 50 transfer -> closed immediately, zero credit, zero sale, marked in dedup
        val itemToIgnore = PendingQueue.pending(context).single { it.phone == ignoredPhone }
        assertNotNull(PendingQueue.ignore(context, itemToIgnore.id))
        assertEquals(0, SubscriberCreditManager.balance(context, ignoredPhone))
        assertTrue(SmsDedup.wasProcessed(context, "fp_maint_ignore_50"))

        // Operator turns Maintenance Mode OFF (resumes Auto-Send)
        ServiceControl.setEnabled(context, true)
        CardQueueProcessor.processNow(context)

        // Ignored transfer stays discarded with ZERO credit and ZERO SMS; kept 100 transfer sends via SIM 1
        assertEquals("Ignored transfer must STILL have zero subscriber credit after resuming services", 0, SubscriberCreditManager.balance(context, ignoredPhone))
        val sim1Sms = lastSentSms(11)
        assertNotNull(sim1Sms)
        assertTrue(sim1Sms!!.contains("100666"))
        assertNull(lastSentSms(22))

        val inFlight = PendingQueue.pending(context).single()
        assertEquals(activePhone, inFlight.phone)
        SmsSentReceiver().handleSentCallback(context, inFlight.id, 0, 1, Activity.RESULT_OK)

        assertEquals(0, SubscriberCreditManager.balance(context, ignoredPhone))
        assertEquals(0, SubscriberCreditManager.balance(context, activePhone))
        assertEquals(1, CardStore.sales(context).size)
        assertEquals(activePhone, CardStore.sales(context).single().phone)
    }

    @Test
    fun `ignoring a REVIEW queue item closes its linked OperationLog row as IGNORED without adding credit`() {
        val phone = "771008800"
        assertTrue(PendingQueue.enqueue(context, "fp_review_ignore", 100, phone, SimRouting.SIM1, 11))
        val queued = PendingQueue.pending(context).single()
        PendingQueue.markForReview(context, queued.id, "تعذر الإرسال مؤقتاً")
        OperationLog.markQueueReview(context, queued.id, "تعذر الإرسال مؤقتاً", 100, phone, SimRouting.SIM1)

        // Before ignore: linked OperationLog row is REVIEW
        assertEquals("REVIEW", OperationLog.recent(context, 10).first { it.queueId == queued.id }.status)

        // Ignore item from queue
        assertNotNull(PendingQueue.ignore(context, queued.id))

        assertTrue(PendingQueue.pending(context).isEmpty())
        assertEquals("Ignoring a REVIEW queue item must NEVER add credit", 0, SubscriberCreditManager.balance(context, phone))
        assertEquals("Ignoring a REVIEW queue item must NEVER record a sale", 0, CardStore.sales(context).size)
        val closedOp = OperationLog.recent(context, 10).first { it.queueId == queued.id }
        assertEquals("Linked OperationLog row must be closed as IGNORED", "IGNORED", closedOp.status)
        assertTrue(
            "AppNotificationCenter must not keep showing REVIEW alert after ignore",
            AppNotificationCenter.loadAll(context).none { it.id == "op_${closedOp.id}_REVIEW" }
        )
    }
}

