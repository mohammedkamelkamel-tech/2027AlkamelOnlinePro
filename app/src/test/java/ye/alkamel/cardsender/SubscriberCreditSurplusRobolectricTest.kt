package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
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
class SubscriberCreditSurplusRobolectricTest {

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
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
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

    private fun clearSentSmsHistory(subId: Int) {
        val smsManager = SimRouting.smsManagerForSubscription(context, subId)
        val shadow: ShadowSmsManager = shadowOf(smsManager)
        shadow.clearLastSentTextMessageParams()
        shadow.clearLastSentMultipartTextMessageParams()
    }

    @Test
    fun `loan 100 plus transfer 150 settles loan saves 50 credit leaves nothing pending and sends zero SMS`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 100)!!
        LoanManager.attachCard(context, loanId, "100112233")
        LoanManager.finishRequest(context, loanId, true)

        // Ensure SIM 1 only has 100-riyal cards (no 50-riyal denomination)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "100990011", SimRouting.SIM1)
        clearSentSmsHistory(11)
        clearSentSmsHistory(22)

        assertTrue(PendingQueue.enqueue(context, "fp_loan100_xfer150", 150, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        // 1. Loan is fully settled (PAID)
        assertNull("Loan must be settled after 150 transfer", LoanManager.active(context, phone))
        val loanRow = LoanManager.records(context).first { it.id == loanId }
        assertEquals("PAID", loanRow.status)
        assertEquals(0, loanRow.effectiveRemaining)

        // 2. Surplus 50 riyal saved as subscriber credit balance
        assertEquals(50, SubscriberCreditManager.balance(context, phone))

        // 3. PendingQueue is completely empty (NOT stuck pending or REVIEW)
        assertTrue("PendingQueue must be empty after saving surplus", PendingQueue.pending(context).isEmpty())

        // 4. Zero SMS dispatched on either SIM
        assertNull("Must NOT send SMS on SIM 1 when saving surplus", lastSentSmsTextForSub(11))
        assertNull("Must NOT send SMS on SIM 2 when saving surplus", lastSentSmsTextForSub(22))

        // 5. OperationLog documents loan settlement + 50 saved credit as SUCCESS
        val ops = OperationLog.recent(context)
        assertTrue(
            "Expected SUCCESS operation log for saved credit surplus",
            ops.any { it.phone == phone && it.status == "SUCCESS" && it.error.contains("50") && it.error.contains("رصيد دائن") }
        )

        // 6. AppNotificationCenter surfaces the saved credit balance
        val notifs = AppNotificationCenter.loadAll(context)
        assertTrue(
            "Expected notification for saved 50 credit",
            notifs.any { it.id == "credit_${phone}_bal50" && it.title.contains("50") }
        )
    }

    @Test
    fun `saved 50 credit plus subsequent 50 transfer combines to 100 delivers card cleanly and zeroes credit`() {
        val phone = "772072056"
        SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "seed_surplus_50",
            surplusAmount = 50,
            sim = SimRouting.SIM1,
            note = "فائض بعد سداد السلفة"
        )
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "100554433", SimRouting.SIM1)
        clearSentSmsHistory(11)
        clearSentSmsHistory(22)

        assertTrue(PendingQueue.enqueue(context, "fp_topup_50", 50, phone, SimRouting.SIM1, 11))
        val queueId = PendingQueue.pending(context).single().id

        CardQueueProcessor.processNow(context)

        // 1. Combined 50 + 50 = 100 delivered a clean 100-riyal card SMS on SIM 1 (subId=11)
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull("Expected 100-riyal card SMS on SIM 1", sentText)
        assertTrue("Expected card code in SMS: $sentText", sentText!!.contains("100554433"))
        assertTrue("Expected denomination 100 in SMS: $sentText", sentText.contains("100"))
        assertTrue("Must NOT contain loan deduction notice: $sentText", !sentText.contains("سداد كامل السلفة"))
        assertNull("SIM 2 must remain unused", lastSentSmsTextForSub(22))

        // 2. Credit balance is now 0
        assertEquals(0, SubscriberCreditManager.balance(context, phone))

        // 3. Simulate Android SMS_SENT RESULT_OK callback
        SmsSentReceiver().handleSentCallback(context, queueId, 0, 1, Activity.RESULT_OK)

        // 4. Queue cleared, OperationLog finished with credit-combination note, and card marked sold
        assertTrue(PendingQueue.pending(context).isEmpty())
        val completedOp = OperationLog.recent(context).firstOrNull { it.queueId == queueId }
        assertNotNull(completedOp)
        assertEquals("SUCCESS", completedOp!!.status)
        assertEquals("100554433", completedOp.card)
        assertTrue("Expected credit combination note: ${completedOp.error}", completedOp.error.contains("تجميع رصيد دائن"))
        assertTrue("Expected card marked sold", CardStore.isCardAllocatedOrSold(context, "100554433"))
    }

    @Test
    fun `loan 100 plus transfer 330 saves 230 credit without auto-sending smaller 200 card then dispensing 200 leaves exact 30 credit and never shows 0 riyal`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 100)!!
        LoanManager.finishRequest(context, loanId, true)

        // Stock has 100 and 200 categories, but NO 230 category
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "100111222", SimRouting.SIM1)
        CardStore.addCategory(context, 200, SimRouting.SIM1)
        CardStore.addCards(context, 200, "200887766", SimRouting.SIM1)
        clearSentSmsHistory(11)
        clearSentSmsHistory(22)

        // Step A: Transfer 330 -> deducts 100 loan, leaves 230. Because no 230 category exists,
        // MUST NOT auto-send a 200-riyal card; saves full 230 credit silently!
        assertTrue(PendingQueue.enqueue(context, "fp_loan100_xfer330", 330, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        assertNull("Loan must be PAID", LoanManager.active(context, phone))
        assertEquals(230, SubscriberCreditManager.balance(context, phone))
        assertTrue("Queue must be empty (not pending)", PendingQueue.pending(context).isEmpty())
        assertNull("Must NOT auto-send any card when no exact 230 category exists", lastSentSmsTextForSub(11))
        assertNull(lastSentSmsTextForSub(22))
        assertEquals("200-riyal stock must remain untouched", 1, CardStore.count(context, 200, SimRouting.SIM1))

        // Idempotent replay check on SubscriberCreditManager
        val replay = SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "idemp_ref_1",
            surplusAmount = 10,
            sim = SimRouting.SIM1
        )
        assertTrue(replay.applied && !replay.alreadyApplied)
        assertEquals(240, replay.newBalance)
        val replayAgain = SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "idemp_ref_1",
            surplusAmount = 10,
            sim = SimRouting.SIM1
        )
        assertTrue(replayAgain.alreadyApplied)
        assertEquals(240, replayAgain.newBalance)

        // Reset back to exact 230 credit to test dispensing 200 -> remaining 30 cleanly
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "exact_230_seed",
            surplusAmount = 230,
            sim = SimRouting.SIM1,
            note = "سداد سلفة 100 ريال وحفظ فائض 230 ريال"
        )

        // Step B: Dispense a 200-riyal card from 230-riyal credit -> remaining MUST be 30 (NOT 0!)
        val dispenseOutcome = ye.alkamel.cardsender.ui.components.QuickCardDispatcher.enqueueCardFromSavedCredit(
            context = context,
            rawPhone = phone,
            cardAmount = 200,
            sim = SimRouting.SIM1,
            nowMillis = 1_760_100_000_000L,
            autoProcess = false
        )
        val zeroRiyalRegex = Regex("""(?<!\d)0\s*ريال""")
        assertTrue(dispenseOutcome.success)
        assertTrue("Feedback must mention remaining 30: ${dispenseOutcome.message}", dispenseOutcome.message.contains("30"))
        assertTrue("Feedback must NOT say 0 riyal: ${dispenseOutcome.message}", !zeroRiyalRegex.containsMatchIn(dispenseOutcome.message))
        assertEquals("Remaining saved credit MUST be 30 riyal", 30, SubscriberCreditManager.balance(context, phone))

        val queueId = PendingQueue.pending(context).single().id
        CardQueueProcessor.processNow(context)

        // Verify SMS includes card 200887766 + remaining 30 riyal and NEVER mentions standalone "0 ريال"
        val sentText = lastSentSmsTextForSub(11)
        assertNotNull("Expected 200-riyal card SMS on SIM 1", sentText)
        assertTrue("Expected card code 200887766 in SMS: $sentText", sentText!!.contains("200887766"))
        assertTrue("Expected remaining 30 riyal in SMS: $sentText", sentText.contains("30 ريال"))
        assertTrue("Must NEVER say 0 riyal while 30 riyal remains: $sentText", !zeroRiyalRegex.containsMatchIn(sentText))

        // Confirm delivery via SmsSentReceiver -> OperationLog must reflect 30 riyal remaining (NOT 0!)
        SmsSentReceiver().handleSentCallback(context, queueId, 0, 1, Activity.RESULT_OK)
        val completedOp = OperationLog.recent(context).firstOrNull { it.queueId == queueId }
        assertNotNull(completedOp)
        assertEquals("SUCCESS", completedOp!!.status)
        assertTrue("Log must reflect remaining 30 riyal: ${completedOp.error}", completedOp.error.contains("30 ريال"))
        assertTrue("Log must NOT say 0 riyal while 30 riyal remains: ${completedOp.error}", !zeroRiyalRegex.containsMatchIn(completedOp.error))

        // Notification center reflects updated 30-riyal credit balance
        val notifs = AppNotificationCenter.loadAll(context)
        assertTrue(notifs.any { it.id == "credit_${phone}_bal30" && it.title.contains("30") })

        // Verify LoanManager.buildRepaymentCardSuffix with positive remaining credit NEVER prints standalone "0 ريال"
        val loanSuffixWithCredit = LoanManager.buildRepaymentCardSuffix(100, remainingCredit = 30)
        assertTrue(loanSuffixWithCredit.contains("30 ريال"))
        assertTrue(!zeroRiyalRegex.containsMatchIn(loanSuffixWithCredit))

        // Step C: Subsequent 70-riyal transfer combines with 30 remaining -> 100 exact match -> auto-delivers 100 card!
        clearSentSmsHistory(11)
        assertTrue(PendingQueue.enqueue(context, "fp_topup_70_to_100", 70, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)

        val finalSms = lastSentSmsTextForSub(11)
        assertNotNull("Expected exact-match 100 card SMS after 30 + 70 = 100", finalSms)
        assertTrue(finalSms!!.contains("100111222"))
        assertEquals(0, SubscriberCreditManager.balance(context, phone))
    }

    @Test
    fun `WalletTransferEngine settles 100 loan saves 230 credit silently without auto-sending 200 card then delivers exact 250 card on next 20 transfer`() {
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 100)!!
        LoanManager.finishRequest(context, loanId, true)

        // Stock has 200 and 250 categories, but NO 230 category
        CardStore.addCategory(context, 200, SimRouting.SIM1)
        CardStore.addCards(context, 200, "200332211", SimRouting.SIM1)
        CardStore.addCategory(context, 250, SimRouting.SIM1)
        CardStore.addCards(context, 250, "250998877", SimRouting.SIM1)

        val sample = "تم استلام حوالة بمبلغ 330 ريال من خالد محمد رصيدك الحالي 5000 ريال"
        val incoming330 = "تم استلام حوالة بمبلغ 330 ريال من خالد محمد رصيدك الحالي 5330 ريال"
        val incoming20 = "تم استلام حوالة بمبلغ 20 ريال من خالد محمد رصيدك الحالي 5350 ريال"

        AutoWalletDb(context).use { db ->
            val walletId = db.insertWallet(
                name = "محفظة الرصيد",
                senderAddress = "KURAIMI",
                sampleMessage = sample,
                enabled = true
            )
            db.insertSubscriber(
                walletId = walletId,
                extractedName = "خالد محمد",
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

        // 1. Incoming 330-riyal wallet transfer -> pays 100 loan, saves 230 credit, sends 0 SMS (does NOT auto-send 200!)
        val handled1 = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "KURAIMI",
            displayOriginating = "KURAIMI",
            rawBody = incoming330,
            smsTimestamp = 1_760_001_000_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled1)
        assertNull("Loan must be PAID", LoanManager.active(context, phone))
        assertEquals(230, SubscriberCreditManager.balance(context, phone))
        assertEquals("Must send ZERO SMS when no exact 230 category exists", 0, dispatchedMessages.size)

        AutoWalletDb(context).use { db ->
            val ops = db.getOperations(limit = 10)
            assertEquals(1, ops.size)
            assertEquals(WalletOperationStatus.SUCCESS, ops[0].status)
        }

        // 2. Subsequent incoming 20-riyal wallet transfer -> combines 230 + 20 = 250 (exact match!) -> delivers 250 card!
        val handled2 = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "KURAIMI",
            displayOriginating = "KURAIMI",
            rawBody = incoming20,
            smsTimestamp = 1_760_002_000_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled2)
        assertEquals("Credit balance must be 0 after delivering exact-match 250 card", 0, SubscriberCreditManager.balance(context, phone))
        assertEquals("Expected exactly 1 card SMS dispatched on exact completion", 1, dispatchedMessages.size)
        assertEquals(phone, dispatchedMessages[0].first)
        assertEquals(11, dispatchedMessages[0].third)
        assertTrue("Expected card code in dispatched SMS: ${dispatchedMessages[0].second}", dispatchedMessages[0].second.contains("250998877"))
    }

    @Test
    fun `LoansScreen renders Saved Credits tab with subscriber saved credit balance and dispense button`() {
        val phone = "772072056"
        CardStore.addCategory(context, 200, SimRouting.SIM1)
        CardStore.addCards(context, 200, "200445566", SimRouting.SIM1)
        SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "ui_credit_230",
            surplusAmount = 230,
            sim = SimRouting.SIM1,
            note = "سداد السلفة وحفظ فائض 230 ريال"
        )

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                LoansScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasText("الأرصدة الدائنة (${ArabicTextFormat.number(1)})")).performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasTestTag("credit_balance_item_$phone")).assertExists()
        composeRule.onNode(
            hasTestTag("credit_balance_badge_$phone") and
                hasAnyDescendant(hasText("رصيد دائن ${ArabicTextFormat.riyal(230)}"))
        ).assertExists()
        composeRule.onNode(hasTestTag("credit_dispense_btn_$phone")).assertExists()
    }

    @Test
    fun `LoansScreen live-updates immediately when 200 loan is paid by 600 transfer moving loan to Paid and showing 400 credit without reopening screen`() {
        val phone1 = "772072056"
        val phone2 = "774836529"

        // Register subscriber name in AutoWalletDb so Saved Credits shows name + phone clearly
        AutoWalletDb(context).use { db ->
            val walletId = db.insertWallet(
                name = "محفظة تجريبية",
                senderAddress = "KURAIMI",
                sampleMessage = "تم استلام حوالة بمبلغ 600 ريال من محمد الكامل رصيدك 1000 ريال",
                enabled = true
            )
            db.insertSubscriber(
                walletId = walletId,
                extractedName = "محمد الكامل",
                phone = phone1,
                sourceMessage = "تم استلام حوالة بمبلغ 600 ريال من محمد الكامل رصيدك 1000 ريال"
            )
        }

        // Seed 2 active loans just like the real-device screenshot: 200 manual + 100 auto
        val loan200Id = LoanManager.createManualPending(context, phone1, SimRouting.SIM1, 200)!!
        LoanManager.attachCard(context, loan200Id, "42137936710")
        LoanManager.finishRequest(context, loan200Id, true)

        val loan100Id = LoanManager.createManualPending(context, phone2, SimRouting.SIM1, 100)!!
        LoanManager.attachCard(context, loan100Id, "100223344")
        LoanManager.finishRequest(context, loan100Id, true)

        // Open LoansScreen BEFORE the 600-riyal transfer arrives
        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                LoansScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // Verify initial state: 2 active loans, 0 credits, 0 paid
        composeRule.onNode(hasText("القائمة (${ArabicTextFormat.number(2)})")).assertExists()
        composeRule.onNode(hasText("الأرصدة الدائنة (${ArabicTextFormat.number(0)})")).assertExists()
        composeRule.onNode(hasText("المسددة (${ArabicTextFormat.number(0)})")).assertExists()
        composeRule.onNode(hasTestTag("loan_active_item_$loan200Id")).assertExists()

        // Verify SmsReceiver parses decimal / YER / comma transfer amounts & Arabic-Indic digits accurately
        val receiver = SmsReceiver()
        assertEquals(600, receiver.extractTransferAmount("تم تحويل مبلغ 600.00 ريال من 772072056"))
        assertEquals(600, receiver.extractTransferAmount("استلمت 600.00 YER من 772072056"))
        assertEquals(1000, receiver.extractTransferAmount("اضيف لحسابك 1,000.00 ريال من 772072056"))
        assertEquals("772072056", LoanManager.normalizePhone("٩٦٧٧٧٢٠٧٢٠٥٦"))

        // Process 600-riyal transfer in background WHILE LoansScreen remains open (no 400 category exists)
        assertTrue(PendingQueue.enqueue(context, "fp_live_600_for_200_loan", 600, phone1, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)
        composeRule.waitForIdle()

        // Immediately reflected WITHOUT reopening LoansScreen!
        composeRule.onNode(hasText("القائمة (${ArabicTextFormat.number(1)})")).assertExists()
        composeRule.onNode(hasText("الأرصدة الدائنة (${ArabicTextFormat.number(1)})")).assertExists()
        composeRule.onNode(hasText("المسددة (${ArabicTextFormat.number(1)})")).assertExists()
        composeRule.onNode(hasTestTag("loan_active_item_$loan200Id")).assertDoesNotExist()
        composeRule.onNode(hasTestTag("loan_active_item_$loan100Id")).assertExists()

        // Switch to Saved Credits tab -> shows subscriber name, phone, and exact 400 riyal credit
        composeRule.onNode(hasText("الأرصدة الدائنة (${ArabicTextFormat.number(1)})")).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("الأرصدة الدائنة المحفوظة (${ArabicTextFormat.riyal(400)})")).assertExists()
        composeRule.onNode(hasTestTag("credit_balance_item_$phone1")).assertExists()
        composeRule.onNode(
            hasTestTag("credit_balance_item_$phone1") and hasAnyDescendant(hasText("محمد الكامل", substring = true))
        ).assertExists()
        composeRule.onNode(
            hasTestTag("credit_balance_badge_$phone1") and
                hasAnyDescendant(hasText("رصيد دائن ${ArabicTextFormat.riyal(400)}"))
        ).assertExists()

        // Switch to Paid tab -> 200-riyal loan appears as settled
        composeRule.onNode(hasText("المسددة (${ArabicTextFormat.number(1)})")).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasTestTag("loan_history_item_$loan200Id")).assertExists()
    }
}
