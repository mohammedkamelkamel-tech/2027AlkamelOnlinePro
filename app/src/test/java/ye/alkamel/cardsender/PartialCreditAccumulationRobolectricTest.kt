package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSmsManager
import org.robolectric.shadows.ShadowSubscriptionManager
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartialCreditAccumulationRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    private data class WalletSentRecord(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val operationUid: String
    )

    private val walletSent = mutableListOf<WalletSentRecord>()

    private val sampleWalletTemplate = """
        استلمت 100.00
        من محمد كامل
        رصيدك2,000.00 ر.ي
    """.trimIndent()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        walletSent.clear()

        // Clean persistent state for deterministic tests
        CardStore.initializeFiles(context)
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        context.getSharedPreferences(StorageConstants.PREF_PROCESSED_SMS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(StorageConstants.PREF_SMS_SENT_PARTS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)

        ServiceControl.setEnabled(context, true)
        UnavailableCardManager.setEnabled(context, false)

        val sim1Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("SIM1")
            .setCarrierName("SIM1")
            .buildSubscriptionInfo()
        val sim2Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(22)
            .setSimSlotIndex(1)
            .setDisplayName("SIM2")
            .setCarrierName("SIM2")
            .buildSubscriptionInfo()
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)
        shadowOf(app).grantPermissions(
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_PHONE_STATE
        )

        SmsDispatchEngine.interSmsSpacingMsOverride = 0L
        SmsDispatchEngine.immediateRetryBackoffMsOverride = 0L
        SmsDispatchEngine.autoRetryEnabled = false
        clearSentSmsHistory(11)
        clearSentSmsHistory(22)

        WalletSmsSender.transport = object : WalletSmsTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                operationUid: String
            ): CardSendResult {
                walletSent.add(WalletSentRecord(phone, message, subscriptionId, operationUid))
                return CardSendResult(true)
            }
        }
    }

    @After
    fun tearDown() {
        SmsDispatchEngine.interSmsSpacingMsOverride = null
        SmsDispatchEngine.immediateRetryBackoffMsOverride = null
        SmsDispatchEngine.autoRetryEnabled = true
        WalletSmsSender.transport = DefaultWalletSmsTransport
    }

    private fun lastSentSmsTextForSub(subId: Int): String? {
        val smsManager = SimRouting.smsManagerForSubscription(context, subId)
        val shadow: ShadowSmsManager = shadowOf(smsManager)
        val lastText = shadow.lastSentTextMessageParams
        if (lastText != null) return lastText.text
        val lastMultipart = shadow.lastSentMultipartTextMessageParams
        return lastMultipart?.parts?.joinToString("")
    }

    private fun clearSentSmsHistory(subId: Int) {
        val smsManager = SimRouting.smsManagerForSubscription(context, subId)
        val shadow: ShadowSmsManager = shadowOf(smsManager)
        shadow.clearLastSentTextMessageParams()
        shadow.clearLastSentMultipartTextMessageParams()
    }

    private fun confirmClassicSmsSent(queueId: String) {
        val sale = PendingQueue.findById(context, queueId)
        assertNotNull("Expected in-flight PendingSale for queueId=$queueId", sale)
        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = queueId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = true
        )
    }

    @Test
    fun `non-loan Jaib subscriber accumulates 50 then 450 and auto-dispenses 500 card with stock deletion`() {
        val phone = "771122334"
        CardStore.addCards(context, 100, "100111", SimRouting.SIM1)
        CardStore.addCards(context, 500, "500999", SimRouting.SIM1)
        val now = 1_770_000_000_000L

        // 1) First partial transfer: 50 riyal (no active loan, no 50 card in stock)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = "استلمت تحويل 50 ريال من $phone",
                smsTimestamp = now,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )

        assertNull("No card SMS should be sent for unmatched 50 riyal", lastSentSmsTextForSub(11))
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertTrue("Queue must not stall on partial credit save", PendingQueue.pending(context).isEmpty())
        assertEquals(1, CardStore.count(context, 500, SimRouting.SIM1))

        val reviewEntry = OperationLog.recent(context, 10).firstOrNull { it.phone == phone && it.status == "REVIEW" }
        assertNotNull("Unmatched partial transfer must be logged clearly in REVIEW", reviewEntry)
        assertEquals(50, reviewEntry!!.amount)
        assertTrue(reviewEntry.error.contains("الرصيد المتراكم"))
        assertTrue(reviewEntry.error.contains("50"))

        // 2) Second transfer: 450 riyal -> combines 50 + 450 = 500 -> auto-dispenses 500 card!
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = "استلمت تحويل 450 ريال من $phone",
                smsTimestamp = now + 60_000L,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )

        val sentText = lastSentSmsTextForSub(11)
        assertNotNull("Card SMS must be dispatched once 50+450 reaches 500", sentText)
        assertTrue("SMS must contain the 500-riyal card number", sentText!!.contains("500999"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))

        val inFlight = PendingQueue.pending(context).single { it.phone == phone }
        confirmClassicSmsSent(inFlight.id)
        assertEquals(0, CardStore.count(context, 500, SimRouting.SIM1))
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
        assertTrue(PendingQueue.pending(context).isEmpty())

        // 3) Reprocessing the older 50-riyal REVIEW entry must NOT double-credit or send a duplicate card!
        clearSentSmsHistory(11)
        val reprocessResult = CardQueueProcessor.reprocessReviewOperationNow(
            context = context,
            op = reviewEntry,
            drainSynchronously = true
        )
        assertFalse("Already-consumed partial credit REVIEW entry must not be double-credited", reprocessResult.success)
        assertEquals(0, SubscriberCreditManager.balance(context, phone))
        assertNull(lastSentSmsTextForSub(11))
    }

    @Test
    fun `multi-step 3 transfers 50 then 150 then 300 accumulate cleanly without prematurely sending 100 card`() {
        val phone = "772233445"
        CardStore.addCards(context, 100, "100222", SimRouting.SIM1)
        CardStore.addCards(context, 500, "500888", SimRouting.SIM1)
        val now = 1_770_000_100_000L

        // Transfer 1: 50 -> accumulated 50 (no 50 card)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 50 ريال من $phone",
                now, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertNull(lastSentSmsTextForSub(11))

        // Transfer 2: 150 -> accumulated 200 (no 200 card; must NOT auto-dispense smaller 100 card)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 150 ريال من $phone",
                now + 30_000L, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        assertEquals(200, SubscriberCreditManager.balance(context, phone))
        assertNull(lastSentSmsTextForSub(11))
        val review200 = OperationLog.recent(context, 10).firstOrNull {
            it.phone == phone && it.status == "REVIEW" && it.error.contains("200")
        }
        assertNotNull("Second partial transfer must log accumulated balance 200 in REVIEW", review200)

        // Transfer 3: 300 -> accumulated 500 -> exact match -> dispenses 500 card!
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 300 ريال من $phone",
                now + 90_000L, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull(sentText)
        assertTrue(sentText!!.contains("500888"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))

        val inFlight = PendingQueue.pending(context).single { it.phone == phone }
        confirmClassicSmsSent(inFlight.id)
        assertEquals(0, CardStore.count(context, 500, SimRouting.SIM1))
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `same-minute back-to-back 50 plus 50 Jaib SMS on SIM 1 combine into single 100 card`() {
        val phone = "773344556"
        CardStore.addCards(context, 100, "100333\n100444", SimRouting.SIM1)
        val sameMinuteBase = 1_770_000_200_000L

        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 50 ريال من $phone",
                sameMinuteBase, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertNull(lastSentSmsTextForSub(11))

        // 4 seconds later (same minute 05:53 AM)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 50 ريال من $phone",
                sameMinuteBase + 4_000L, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull(sentText)
        assertTrue(sentText!!.contains("100333"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))

        val inFlight = PendingQueue.pending(context).single { it.phone == phone }
        confirmClassicSmsSent(inFlight.id)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `AutoWallet non-loan partial transfers 50 then 450 accumulate dispense 500 card and prevent double-resend`() {
        val phone = "774455667"
        CardStore.addCards(context, 100, "100555", SimRouting.SIM1)
        CardStore.addCards(context, 500, "500777", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val walletId = db.insertWallet("محفظة الكريمي", "Kuraimi", sampleWalletTemplate, enabled = true)
            db.insertSubscriber(walletId, "محمد كامل", phone, sampleWalletTemplate)
        }

        // 1) 50.00 partial wallet transfer (no loan, no 50 card)
        val sms50 = "استلمت 50.00\nمن محمد كامل\nرصيدك2,050.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", sms50, 10_000L, SimRouting.SIM1, 11))

        assertEquals(0, walletSent.size)
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        val opsAfter50 = AutoWalletDb(context).use { it.getOperations() }
        assertEquals(1, opsAfter50.size)
        assertEquals(WalletOperationStatus.NO_CARD_FOUND, opsAfter50.first().status)
        assertTrue(opsAfter50.first().failureReason.contains("الرصيد المتراكم"))
        assertTrue(opsAfter50.first().failureReason.contains("50"))
        val reviewLog = OperationLog.recent(context, 10).firstOrNull { it.phone == phone && it.status == "REVIEW" }
        assertNotNull("Partial wallet transfer must also be visible in OperationLog REVIEW", reviewLog)

        // 2) 450.00 wallet transfer -> combines 50 + 450 = 500 -> dispenses 500 card
        val sms450 = "استلمت 450.00\nمن محمد كامل\nرصيدك2,500.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", sms450, 20_000L, SimRouting.SIM1, 11))

        assertEquals(1, walletSent.size)
        assertEquals(phone, walletSent[0].phone)
        assertTrue(walletSent[0].message.contains("500777"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))

        // Confirm SMS delivery -> deletes 500777 from stock
        WalletSmsSentReceiver().handleSentCallback(context, walletSent[0].operationUid, 0, 1, Activity.RESULT_OK)
        assertEquals(0, CardStore.count(context, 500, SimRouting.SIM1))

        // 3) Attempting manual resend on the older 50-riyal NO_CARD_FOUND op must be blocked (credit already spent)
        val resendBlocked = WalletTransferEngine.resendOperation(context, opsAfter50.first().operationUid)
        assertFalse("Consumed partial wallet credit must not be re-dispensed", resendBlocked.success)
        assertTrue(resendBlocked.error.contains("استهلاك الرصيد المتراكم"))
    }

    @Test
    fun `active loan deduction and post-loan surplus accumulation continue working without conflict`() {
        val phone = "775566778"
        CardStore.addCards(context, 100, "100666", SimRouting.SIM1)
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 100)
        assertNotNull(loanId)
        LoanManager.finishRequest(context, loanId!!, true)
        val now = 1_770_000_300_000L

        // 150 transfer settles 100 loan + saves 50 surplus (SUCCESS, no SMS)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 150 ريال من $phone",
                now, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        assertNull(LoanManager.active(context, phone))
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertNull(lastSentSmsTextForSub(11))

        // Follow-up 50 transfer combines 50 + 50 = 100 -> dispenses 100 card
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 50 ريال من $phone",
                now + 10_000L, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull(sentText)
        assertTrue(sentText!!.contains("100666"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))
        val inFlight = PendingQueue.pending(context).single { it.phone == phone }
        confirmClassicSmsSent(inFlight.id)
        assertEquals(0, CardStore.count(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `reprocessing saved partial credit REVIEW entry after restocking dispenses card once and zeroes credit`() {
        val phone = "776677889"
        CardStore.addCards(context, 100, "100777", SimRouting.SIM1)
        val now = 1_770_000_400_000L

        // 250 arrives while no 250 card is in stock -> saved as 250 partial credit + REVIEW entry
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context, "Jaib", "Jaib", "استلمت تحويل 250 ريال من $phone",
                now, SimRouting.SIM1, 11, drainSynchronously = true
            )
        )
        assertEquals(250, SubscriberCreditManager.balance(context, phone))
        assertNull(lastSentSmsTextForSub(11))
        val reviewOp = OperationLog.recent(context, 10).first { it.phone == phone && it.status == "REVIEW" }

        // Operator restocks 250-riyal card and taps reprocess on REVIEW entry
        CardStore.addCards(context, 250, "250999", SimRouting.SIM1)
        val result = CardQueueProcessor.reprocessReviewOperationNow(
            context = context,
            op = reviewOp,
            drainSynchronously = true
        )
        assertTrue("Reprocessing after restock should succeed: ${result.error}", result.success)
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull(sentText)
        assertTrue(sentText!!.contains("250999"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))

        val inFlight = PendingQueue.pending(context).single { it.phone == phone }
        confirmClassicSmsSent(inFlight.id)
        assertEquals(0, CardStore.count(context, 250, SimRouting.SIM1))
    }
}
