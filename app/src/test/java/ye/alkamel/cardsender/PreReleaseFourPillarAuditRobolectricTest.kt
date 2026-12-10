package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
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
import org.robolectric.shadows.ShadowSubscriptionManager
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreReleaseFourPillarAuditRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    private val sentWalletOps = mutableListOf<String>()
    private val sentContestEntries = mutableListOf<String>()

    private val walletTemplate = """
        استلمت 100.00
        من محمد كامل
        رصيدك1,191.64 ر.ي
    """.trimIndent()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        sentWalletOps.clear()
        sentContestEntries.clear()

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        context.deleteDatabase("alkamel_auto_wallet.db")

        listOf(
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SIM_ROUTING_CACHE,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_CONTEST_SMS_PARTS,
            StorageConstants.PREF_WALLET_SMS_PARTS,
            StorageConstants.PREF_SMS_SENT_PARTS,
            StorageConstants.PREF_REWARD_SMS_PARTS,
            StorageConstants.PREF_UNAVAILABLE_SMS_PARTS,
            StorageConstants.PREF_SETTINGS
        ).forEach { pref ->
            context.getSharedPreferences(pref, Context.MODE_PRIVATE).edit().clear().commit()
        }

        val sim1Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("YemenMobile SIM1")
            .setCarrierName("YemenMobile")
            .buildSubscriptionInfo()
        val sim2Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(22)
            .setSimSlotIndex(1)
            .setDisplayName("YOU SIM2")
            .setCarrierName("YOU")
            .buildSubscriptionInfo()
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)

        shadowOf(app).grantPermissions(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE
        )

        CardStore.initializeFiles(context)

        WalletSmsSender.transport = object : WalletSmsTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                operationUid: String
            ): CardSendResult {
                sentWalletOps.add(operationUid)
                return CardSendResult(true)
            }
        }
        ContestPrizeSender.transport = object : ContestPrizeTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                questionId: String,
                entryId: String
            ): CardSendResult {
                sentContestEntries.add(entryId)
                return CardSendResult(true)
            }
        }
    }

    @After
    fun tearDown() {
        WalletSmsSender.transport = DefaultWalletSmsTransport
        ContestPrizeSender.transport = DefaultContestPrizeTransport
    }

    @Test
    fun `pillar1_walletGenericFailureLocksCardAmbiguouslyAndNeverReusesItForAnotherTransfer`() {
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "111122223333\n444455556666", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب", "JAIB", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "777111222", walletTemplate)
            db.insertSubscriber(wId, "علي سالم", "777333444", walletTemplate)
        }

        val sms1 = "استلمت 100.00\nمن محمد كامل\nرصيدك900.00 ر.ي"
        val handled1 = WalletTransferEngine.handleIncomingSms(
            context, "JAIB", "JAIB", sms1, 1_700_000_000_000L, SimRouting.SIM1, 11
        )
        assertTrue(handled1)
        assertEquals(1, sentWalletOps.size)
        val op1Uid = sentWalletOps[0]

        // Simulate ambiguous RESULT_ERROR_GENERIC_FAILURE from Telephony
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = op1Uid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_GENERIC_FAILURE
        )

        // Card 111122223333 must remain locked (AMBIGUOUS_LOCKED) so next transfer MUST use 444455556666!
        assertTrue(AutoWalletCardLock.allLockedCards(context).contains("111122223333"))

        val sms2 = "استلمت 100.00\nمن علي سالم\nرصيدك1,000.00 ر.ي"
        val handled2 = WalletTransferEngine.handleIncomingSms(
            context, "JAIB", "JAIB", sms2, 1_700_000_010_000L, SimRouting.SIM1, 11
        )
        assertTrue(handled2)
        assertEquals(2, sentWalletOps.size)

        AutoWalletDb(context).use { db ->
            val op2 = db.getOperationByUid(sentWalletOps[1])
            assertNotNull(op2)
            assertEquals("444455556666", op2!!.cardNumber)
        }
    }

    @Test
    fun `pillar1_cardStoreMoveBetweenSim2CategoriesWorksAndSkipsAutoWalletLockedCards`() {
        CardStore.addCategory(context, 300, SimRouting.SIM2)
        CardStore.addCategory(context, 600, SimRouting.SIM2)
        CardStore.addCards(context, 300, "700011112222\n700033334444", SimRouting.SIM2)

        // Reserve 700011112222 IN_FLIGHT via an active WalletTransferEngine dispatch on SIM2
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب SIM2", "JAIB_S2", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "777111222", walletTemplate)
        }
        val sms = "استلمت 300.00\nمن محمد كامل\nرصيدك900.00 ر.ي"
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "JAIB_S2", "JAIB_S2", sms, 1_700_000_005_000L, SimRouting.SIM2, 22
            )
        )
        assertTrue(AutoWalletCardLock.allLockedCards(context).contains("700011112222"))

        // Attempting to move both cards from SIM2-300 to SIM2-600 must skip locked 700011112222 and move only 700033334444
        val moved = CardStore.moveCardsBetween(
            context = context,
            fromAmount = 300,
            toAmount = 600,
            raw = "700011112222\n700033334444",
            fromSim = SimRouting.SIM2,
            toSim = SimRouting.SIM2
        )
        assertEquals(1, moved)
        assertEquals(listOf("700011112222"), CardStore.cards(context, 300, SimRouting.SIM2))
        assertEquals(listOf("700033334444"), CardStore.cards(context, 600, SimRouting.SIM2))

        // Manual bulk delete must also skip IN_FLIGHT locked cards
        val deleted = CardStore.deleteCards(context, 300, listOf("700011112222"), SimRouting.SIM2)
        assertEquals(0, deleted)
        assertEquals(listOf("700011112222"), CardStore.cards(context, 300, SimRouting.SIM2))
    }

    @Test
    fun `pillar1_smsSentReceiverClearsStaleMultipartPartsOnFailureAndPendingQueueSanitizesNewlines`() {
        assertTrue(
            PendingQueue.enqueue(
                context = context,
                fingerprint = "fp-multi-1",
                amount = 100,
                phone = "777555666",
                sim = SimRouting.SIM1,
                subscriptionId = 11
            )
        )
        val queueId = PendingQueue.pending(context).first { it.fingerprint == "fp-multi-1" }.id
        assertTrue(PendingQueue.markProcessing(context, queueId))

        // Part 0 succeeds, then Part 1 fails -> tracker key MUST be cleared!
        val receiver = SmsSentReceiver()
        receiver.handleSentCallback(context, queueId, 0, 2, Activity.RESULT_OK, drainSynchronously = false)
        val tracker = context.getSharedPreferences(StorageConstants.PREF_SMS_SENT_PARTS, Context.MODE_PRIVATE)
        assertEquals(setOf("0"), tracker.getStringSet("parts_$queueId", emptySet()))

        receiver.handleSentCallback(context, queueId, 1, 2, SmsManager.RESULT_ERROR_GENERIC_FAILURE, drainSynchronously = false)
        assertTrue(tracker.getStringSet("parts_$queueId", emptySet()).isNullOrEmpty())

        // PendingQueue.markRetryable must strip actual \n and \r without breaking pipe serialization
        assertTrue(PendingQueue.enqueue(context, "fp-nl-1", 100, "777555667", SimRouting.SIM1, 11))
        val queueId2 = PendingQueue.pending(context).first { it.fingerprint == "fp-nl-1" }.id
        PendingQueue.markRetryable(context, queueId2, "line1\nline2\rline3")
        val reloaded = PendingQueue.pending(context).firstOrNull { it.id == queueId2 }
        assertNotNull(reloaded)
        assertEquals("RETRYABLE", reloaded!!.state)
        assertFalse(reloaded.error.contains("\n"))
        assertFalse(reloaded.error.contains("\r"))
    }

    @Test
    fun `pillar2_manualLoan200ThenTransfer430Saves230CreditThenTransfer20AutoDispenses250`() {
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCategory(context, 200, SimRouting.SIM1)
        CardStore.addCategory(context, 250, SimRouting.SIM1)
        CardStore.addCards(context, 250, "999900001111", SimRouting.SIM1)

        val phone = "777888999"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 200)
        assertNotNull(loanId)
        assertTrue(LoanManager.attachCard(context, loanId!!, "200011112222"))
        LoanManager.finishRequest(context, loanId, true)
        assertEquals(200, LoanManager.active(context, phone)?.effectiveRemaining)

        // Step 1: Transfer 430 -> deduct 200 loan (PAID), remaining 230 has no exact category -> saved as credit, NO card sent!
        val deduction = LoanManager.applyDeductionForReference(context, phone, "ref-1", 430)
        assertTrue(deduction.applied)
        assertEquals(200, deduction.deductedAmount)
        assertEquals(0, deduction.remainingAmount)
        assertTrue(deduction.fullyPaid)
        assertNull(LoanManager.active(context, phone))

        val surplus = 430 - deduction.deductedAmount
        assertEquals(230, surplus)
        assertNull(SubscriberCreditManager.findBestDeliverableCategory(context, surplus, SimRouting.SIM1))

        val creditOutcome = SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "ref-1",
            surplusAmount = surplus,
            sim = SimRouting.SIM1,
            note = "فائض سداد السلفة"
        )
        assertEquals(230, creditOutcome.newBalance)
        assertEquals(1, CardStore.count(context, 250, SimRouting.SIM1))

        // Step 2: Subsequent transfer 20 -> combined 230 + 20 = 250 matches exact 250 category!
        val combined = SubscriberCreditManager.balance(context, phone) + 20
        assertEquals(250, combined)
        val matched = SubscriberCreditManager.findBestDeliverableCategory(context, combined, SimRouting.SIM1)
        assertEquals(250, matched)
        val settlement = SubscriberCreditManager.settleCombinedForReference(
            context = context,
            phone = phone,
            refId = "ref-2",
            transferAfterLoan = 20,
            deliveredCardAmount = 250,
            sim = SimRouting.SIM1,
            note = "تجميع الرصيد الدائن + تحويل 20"
        )
        assertEquals(230, settlement.previousBalance)
        assertEquals(0, settlement.newBalance)
        assertEquals(0, SubscriberCreditManager.balance(context, phone))
    }

    @Test
    fun `pillar2_autoWalletInvalidSimRouteDoesNotMutateActiveLoanOrCredit`() {
        // Only SIM1 active; SIM2 absent and cache cleared
        val sim1Only: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("YemenMobile SIM1")
            .setCarrierName("YemenMobile")
            .buildSubscriptionInfo()
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Only)
        context.getSharedPreferences(StorageConstants.PREF_SIM_ROUTING_CACHE, Context.MODE_PRIVATE)
            .edit().clear().commit()

        CardStore.addCategory(context, 100, SimRouting.SIM2)
        CardStore.addCards(context, 100, "888811112222", SimRouting.SIM2)

        val phone = "777444555"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM2, 100)!!
        LoanManager.attachCard(context, loanId, "100022223333")
        LoanManager.finishRequest(context, loanId, true)
        SubscriberCreditManager.addCreditForReference(context, phone, "init-credit", 50, SimRouting.SIM2, "رصيد سابق")

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب SIM2", "JAIB2", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", phone, walletTemplate)
        }

        // Incoming on SIM2 while SIM2 subscription is unavailable -> MUST fail BEFORE deducting loan or credit!
        val sms = "استلمت 150.00\nمن محمد كامل\nرصيدك500.00 ر.ي"
        val handled = WalletTransferEngine.handleIncomingSms(
            context, "JAIB2", "JAIB2", sms, 1_700_000_020_000L, SimRouting.SIM2, SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        assertTrue(handled)
        assertEquals(100, LoanManager.active(context, phone)?.effectiveRemaining)
        assertEquals(50, SubscriberCreditManager.balance(context, phone))
        assertTrue(sentWalletOps.isEmpty())
    }

    @Test
    fun `pillar3_contestFailedPrizeDeliveryRetainsPrizeCardAndRetryNeverDoubleAwardsWinner`() {
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "555511110001", SimRouting.SIM1)

        // Make two eligible subscribers (10 confirmed purchases each)
        val winner1 = "777100001"
        val winner2 = "777100002"
        repeat(10) {
            SaleCounter.recordConfirmed(context, winner1)
            SaleCounter.recordConfirmed(context, winner2)
        }

        val now = 1_700_100_000_000L
        val q = ContestManager.createQuestion(
            context = context,
            questionText = "متى انتهت الحرب العالمية الثانية؟",
            correctAnswerRaw = "1945",
            prizeCategory = 100,
            durationMinutes = 10,
            sim = SimRouting.SIM1,
            nowMillis = now
        )
        assertNotNull(q)

        ContestManager.handleIncomingSms(context, winner1, "ج 1945", SimRouting.SIM1, 11, now + 1_000L)
        ContestManager.handleIncomingSms(context, winner2, "ج 1945", SimRouting.SIM1, 11, now + 2_000L)

        // Expire question: winner1 gets 555511110001 (WINNER_SENDING), winner2 gets WINNER_NO_STOCK
        val summary1 = ContestManager.evaluateAndSettleExpired(context, now + 11 * 60_000L)
        assertEquals(1, summary1.questionsEvaluated)
        assertEquals(1, summary1.prizesSubmitted)
        assertEquals(1, summary1.outOfStockWinners)

        val afterSettle = ContestManager.questions(context).first { it.id == q!!.id }
        val e1 = afterSettle.entries.first { it.phone == winner1 }
        val e2 = afterSettle.entries.first { it.phone == winner2 }
        assertEquals(ContestEntryStatus.WINNER_SENDING, e1.status)
        assertEquals("555511110001", e1.prizeCard)
        assertEquals(ContestEntryStatus.WINNER_NO_STOCK, e2.status)

        // Ambiguous SMS failure for winner1 -> prizeCard MUST stay "555511110001" and card MUST stay out of stock!
        ContestManager.finishPrizeDelivery(
            context = context,
            questionId = q!!.id,
            entryId = e1.id,
            success = false,
            errorReason = "خطأ عام من الشبكة",
            hadEarlierConfirmedParts = false
        )
        assertEquals(0, CardStore.count(context, 100, SimRouting.SIM1))

        val afterFail = ContestManager.questions(context).first { it.id == q.id }
        val e1Failed = afterFail.entries.first { it.phone == winner1 }
        assertEquals(ContestEntryStatus.WINNER_SEND_FAILED, e1Failed.status)
        assertEquals("555511110001", e1Failed.prizeCard)

        // Restock 2 fresh cards and retry pending winner prizes:
        // ONLY winner2 (WINNER_NO_STOCK) should get a card; winner1 MUST NOT be issued a second card!
        CardStore.addCards(context, 100, "555511110002\n555511110003", SimRouting.SIM1)
        val retrySummary = ContestManager.retryPendingWinnerPrizes(context, q.id, now + 12 * 60_000L)
        assertEquals(1, retrySummary.prizesSubmitted)

        val afterRetry = ContestManager.questions(context).first { it.id == q.id }
        assertEquals("555511110001", afterRetry.entries.first { it.phone == winner1 }.prizeCard)
        assertEquals(ContestEntryStatus.WINNER_SEND_FAILED, afterRetry.entries.first { it.phone == winner1 }.status)
        assertEquals("555511110002", afterRetry.entries.first { it.phone == winner2 }.prizeCard)
        assertEquals(ContestEntryStatus.WINNER_SENDING, afterRetry.entries.first { it.phone == winner2 }.status)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `pillar4_bootReceiverRecoversInterruptedStateAndSettlesExpiredContestsWithNoUi`() {
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "666611110001", SimRouting.SIM1)

        val winner = "777900001"
        repeat(10) { SaleCounter.recordConfirmed(context, winner) }

        val past = System.currentTimeMillis() - 30 * 60_000L
        val q = ContestManager.createQuestion(
            context = context,
            questionText = "كم عدد أشهر السنة؟",
            correctAnswerRaw = "12",
            prizeCategory = 100,
            durationMinutes = 5,
            sim = SimRouting.SIM1,
            nowMillis = past
        )!!
        ContestManager.handleIncomingSms(context, winner, "ج 12", SimRouting.SIM1, 11, past + 1_000L)

        // Trigger BootReceiver with ACTION_BOOT_COMPLETED (no Activity / UI closed)
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        val settled = ContestManager.questions(context).first { it.id == q.id }
        val entry = settled.entries.first { it.phone == winner }
        assertEquals(ContestEntryStatus.WINNER_SENDING, entry.status)
        assertEquals("666611110001", entry.prizeCard)
        assertEquals(1, sentContestEntries.size)
    }
}
