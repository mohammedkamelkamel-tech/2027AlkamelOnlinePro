package ye.alkamel.cardsender

import android.Manifest
import android.app.Application
import android.content.Context
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSmsManager
import org.robolectric.shadows.ShadowSubscriptionManager
import ye.alkamel.cardsender.ui.screens.LoansScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class ManualLoanDeductionRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        CardStore.initializeFiles(context)
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        context.getSharedPreferences(StorageConstants.PREF_PROCESSED_SMS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(StorageConstants.PREF_SMS_SENT_PARTS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
        AppNotificationCenter.clearReadState(context)
        ServiceControl.setEnabled(context, true)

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
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)
    }

    @After
    fun tearDown() {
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

    @Test
    fun `partial deduction of 100 from 250 manual loan updates remaining to 150 sends SMS and prevents duplicate deduction`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 250)!!
        LoanManager.attachCard(context, loanId, "250112233")
        LoanManager.finishRequest(context, loanId, true)

        val stock100Before = CardStore.count(context, 100, SimRouting.SIM1)

        // Customer later purchases/transfers 100 riyal (< 250 active loan)
        assertTrue(PendingQueue.enqueue(context, "fp_partial_100", 100, phone, SimRouting.SIM1, 11))
        val queueId = PendingQueue.pending(context).single().id

        CardQueueProcessor.processNow(context)

        // 1) Loan remains ACTIVE with remainingAmount = 150, paidAmount = 100, original = 250
        val updatedLoan = LoanManager.active(context, phone)
        assertNotNull(updatedLoan)
        assertEquals(250, updatedLoan!!.amount)
        assertEquals(150, updatedLoan.effectiveRemaining)
        assertEquals(100, updatedLoan.paidAmount)
        assertTrue(updatedLoan.hasPartialPayments)
        assertTrue(updatedLoan.isManual)

        // 2) No card was consumed from inventory
        assertEquals(stock100Before, CardStore.count(context, 100, SimRouting.SIM1))

        // 3) Explanatory SMS sent on SIM 1 (subId = 11) detailing deducted (100) and remaining (150)
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull("Expected deduction SMS via SIM 1", sentText)
        assertTrue("Expected deducted amount 100 in SMS: $sentText", sentText!!.contains("100"))
        assertTrue("Expected remaining amount 150 in SMS: $sentText", sentText.contains("150"))

        // 4) Idempotency: re-applying same reference must NOT deduct a second time
        val replay = LoanManager.applyDeductionForReference(context, phone, queueId, 100)
        assertTrue(replay.applied)
        assertTrue(replay.alreadyApplied)
        assertEquals(150, LoanManager.active(context, phone)?.effectiveRemaining)

        // 5) Notification center reflects partial deduction & remaining 150
        val loanNotifs = AppNotificationCenter.loadAll(context).filter { it.category == NotificationCategory.LOANS }
        assertTrue(loanNotifs.any { it.id == "loan_${loanId}_ACTIVE_rem150" && it.title.contains("150") })
    }

    @Test
    fun `exact full repayment closes loan to PAID and sends full-repayment confirmation SMS`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 250)!!
        LoanManager.finishRequest(context, loanId, true)

        // First partial payment: 100 -> 150 remaining
        val first = LoanManager.applyDeductionForReference(context, phone, "q-step-1", 100)
        assertEquals(150, first.remainingAmount)
        assertFalse(first.fullyPaid)

        // Second purchase equals remaining 150 -> settles full loan!
        assertTrue(PendingQueue.enqueue(context, "fp_exact_150", 150, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        assertNull("Loan must be closed after exact repayment", LoanManager.active(context, phone))
        val closed = LoanManager.records(context).first { it.id == loanId }
        assertEquals("PAID", closed.status)
        assertEquals(0, closed.effectiveRemaining)

        val sentText = lastSentSmsTextForSub(11)
        assertNotNull(sentText)
        assertTrue("Expected 150 deducted in SMS: $sentText", sentText!!.contains("150"))
        assertTrue("Expected full settlement text in SMS: $sentText", sentText.contains("سداد كامل السلفة"))
        assertTrue("Expected 0 remaining in SMS: $sentText", sentText.contains("0"))
    }

    @Test
    fun `purchase larger than remaining loan settles loan and delivers surplus card with repayment suffix`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 250)!!
        LoanManager.finishRequest(context, loanId, true)
        LoanManager.applyDeductionForReference(context, phone, "q-init-100", 100) // remaining = 150

        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "100778899", SimRouting.SIM1)

        // Transfer of 250 settles remaining 150 and delivers a 100-riyal surplus card
        assertTrue(PendingQueue.enqueue(context, "fp_surplus_250", 250, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        assertNull(LoanManager.active(context, phone))
        val closed = LoanManager.records(context).first { it.id == loanId }
        assertEquals("PAID", closed.status)
        assertEquals(0, closed.effectiveRemaining)

        val sentText = lastSentSmsTextForSub(11)
        assertNotNull(sentText)
        assertTrue("Expected surplus card code in SMS: $sentText", sentText!!.contains("100778899"))
        assertTrue("Expected deducted 150 in SMS: $sentText", sentText.contains("150"))
        assertTrue(
            "Expected combined loan deduction wording in SMS: $sentText",
            sentText.contains("خصم سلفة 150 ريال")
        )
    }

    @Test
    fun `WalletTransferEngine deducts partial manual loan sends notice SMS and blocks duplicate replay`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 250)!!
        LoanManager.finishRequest(context, loanId, true)

        val sample = "تم استلام حوالة بمبلغ 100 ريال من احمد علي رصيدك الحالي 5000 ريال"
        val incoming = "تم استلام حوالة بمبلغ 100 ريال من احمد علي رصيدك الحالي 5100 ريال"
        AutoWalletDb(context).use { db ->
            val walletId = db.insertWallet(
                name = "محفظة تجريبية",
                senderAddress = "KURAIMI",
                sampleMessage = sample,
                enabled = true
            )
            db.insertSubscriber(
                walletId = walletId,
                extractedName = "احمد علي",
                phone = phone,
                sourceMessage = sample
            )
        }

        val dispatchedMessages = mutableListOf<Triple<String, String, Int>>()
        WalletSmsSender.transport = object : WalletSmsTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                operationUid: String
            ): CardSendResult {
                dispatchedMessages.add(Triple(phone, message, subscriptionId))
                return CardSendResult(true)
            }
        }

        // First incoming transfer of 100 riyal -> deducts 100 from 250 loan (remaining 150) + sends notice SMS
        val handled1 = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "KURAIMI",
            displayOriginating = "KURAIMI",
            rawBody = incoming,
            smsTimestamp = 1_760_000_200_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled1)
        assertEquals(1, dispatchedMessages.size)
        assertEquals(phone, dispatchedMessages[0].first)
        assertEquals(11, dispatchedMessages[0].third)
        assertTrue(dispatchedMessages[0].second.contains("100"))
        assertTrue(dispatchedMessages[0].second.contains("150"))
        assertEquals(150, LoanManager.active(context, phone)?.effectiveRemaining)

        // Exact duplicate SMS replay -> MUST be blocked (no 2nd deduction, no 2nd SMS)
        val handled2 = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "KURAIMI",
            displayOriginating = "KURAIMI",
            rawBody = incoming,
            smsTimestamp = 1_760_000_200_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled2)
        assertEquals(1, dispatchedMessages.size)
        assertEquals(150, LoanManager.active(context, phone)?.effectiveRemaining)
    }

    @Test
    fun `LoansScreen renders original denomination and remaining balance badge after partial deduction`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 250)!!
        LoanManager.attachCard(context, loanId, "2509988")
        LoanManager.finishRequest(context, loanId, true)
        LoanManager.applyDeductionForReference(context, phone, "q-ui-100", 100)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                LoansScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(
            hasTestTag("loan_source_badge_$loanId") and hasAnyDescendant(hasText("سلفة يدوية"))
        ).assertExists()
        composeRule.onNode(
            hasTestTag("loan_amount_badge_$loanId") and hasAnyDescendant(hasText("فئة ${ArabicTextFormat.riyal(250)}"))
        ).assertExists()
        composeRule.onNode(
            hasTestTag("loan_remaining_badge_$loanId") and hasAnyDescendant(hasText("متبقي ${ArabicTextFormat.riyal(150)}"))
        ).assertExists()
    }
}
