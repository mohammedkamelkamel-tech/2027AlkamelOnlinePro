package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.Uri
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
class ContestSchedulingRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    private data class SentSms(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val questionId: String,
        val entryId: String
    )

    private val sentMessages = mutableListOf<SentSms>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        sentMessages.clear()

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_OUT_OF_WINDOW_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()

        listOf(
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_CONTEST_SMS_PARTS,
            StorageConstants.PREF_SETTINGS
        ).forEach { pref ->
            context.getSharedPreferences(pref, Context.MODE_PRIVATE).edit().clear().commit()
        }

        val sim1Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("Default SIM")
            .setCarrierName("YemenMobile")
            .buildSubscriptionInfo()
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(1)
        shadowOf(tm).setActiveModemCount(1)

        shadowOf(app).grantPermissions(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE
        )

        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.DEFAULT_SIM)
        CardStore.addCategory(context, 250, SimRouting.DEFAULT_SIM)

        ContestPrizeSender.transport = object : ContestPrizeTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                questionId: String,
                entryId: String
            ): CardSendResult {
                sentMessages.add(SentSms(phone, message, subscriptionId, questionId, entryId))
                return CardSendResult(true)
            }
        }
    }

    @After
    fun tearDown() {
        ContestPrizeSender.transport = DefaultContestPrizeTransport
        AlKamelBackgroundService.cancelContestExpiryWake()
    }

    private fun seedPurchases(phone: String, count: Int) {
        repeat(count) { SaleCounter.recordConfirmed(context, phone) }
    }

    private fun confirmDelivery(sms: SentSms) {
        ContestPrizeSentReceiver().handleSentCallback(
            context = context,
            questionId = sms.questionId,
            entryId = sms.entryId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK
        )
    }

    @Test
    fun futureScheduledQuestion_lifecycleOutOfWindowActivationAndPrizeSettlement() {
        val base = 1_750_000_000_000L
        val startAt = base + 10 * 60_000L
        val endAt = base + 40 * 60_000L

        CardStore.addCards(context, 100, "910000001\n910000002", SimRouting.DEFAULT_SIM)
        seedPurchases("771000101", 12)
        seedPurchases("771000102", 15)
        seedPurchases("771000103", 11)

        // Invalid time ranges must be rejected cleanly
        assertNull(
            ContestManager.createScheduledQuestion(
                context = context,
                questionText = "سؤال خاطئ",
                correctAnswerRaw = "2026",
                prizeCategory = 100,
                startsAtMillis = endAt,
                endsAtMillis = startAt,
                nowMillis = base
            )
        )

        val q = ContestManager.createScheduledQuestion(
            context = context,
            questionText = "في أي عام تأسست الشركة؟",
            correctAnswerRaw = "2020",
            prizeCategory = 100,
            startsAtMillis = startAt,
            endsAtMillis = endAt,
            nowMillis = base
        )
        assertNotNull(q)
        assertEquals(ContestQuestionStatus.SCHEDULED, q!!.status)
        assertTrue(q.isScheduledMode)
        assertEquals(30, q.durationMinutes)
        assertEquals(startAt, ContestManager.nextTransitionMillis(context, base))

        // 1) Answer BEFORE start -> isolated in outOfWindowEntries, NOT mixed into q.entries
        val earlyRes = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000101",
            rawBody = "ج 2020",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = base + 5 * 60_000L
        )
        assertTrue(earlyRes.handled)
        assertFalse(earlyRes.accepted)
        assertTrue(earlyRes.outOfWindow)
        assertEquals(q.id, earlyRes.questionId)
        assertEquals(0, ContestManager.questions(context).single().entries.size)
        val oowBefore = ContestManager.outOfWindowEntries(context)
        assertEquals(1, oowBefore.size)
        assertEquals(ContestOutOfWindowReason.BEFORE_START, oowBefore.single().reason)
        assertEquals(q.id, oowBefore.single().nearestQuestionId)

        // 2) At startAt -> auto-activates to ACTIVE, nextTransition becomes endAt
        val activationSummary = ContestManager.evaluateAndSettleExpired(context, startAt)
        assertEquals(1, activationSummary.questionsActivated)
        assertEquals(0, activationSummary.questionsEvaluated)
        assertEquals(ContestQuestionStatus.ACTIVE, ContestManager.questions(context).single().status)
        assertEquals(endAt, ContestManager.nextTransitionMillis(context, startAt))

        // 3) Valid answers during [startAt, endAt) link strictly to q.id; duplicates blocked
        val valid1 = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000101",
            rawBody = "ج 2020",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 60_000L
        )
        assertTrue(valid1.accepted)
        assertFalse(valid1.outOfWindow)
        assertEquals(q.id, valid1.questionId)

        val dup1 = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000101",
            rawBody = "ج 2020",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 120_000L
        )
        assertTrue(dup1.handled)
        assertFalse(dup1.accepted)

        val valid2 = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000102",
            rawBody = "ج ٢٠٢٠",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 180_000L
        )
        assertTrue(valid2.accepted)
        assertEquals(q.id, valid2.questionId)

        // No prizes dispensed before endAt
        assertEquals(0, sentMessages.size)
        assertEquals(2, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))

        // 4) Late answer arriving AFTER endAt triggers auto-settlement of q AND is logged as AFTER_END
        val lateRes = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000103",
            rawBody = "ج 2020",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = endAt + 10_000L
        )
        assertTrue(lateRes.handled)
        assertFalse(lateRes.accepted)
        assertTrue(lateRes.outOfWindow)

        // Both in-window winners received distinct prize cards; late sender got NOTHING
        assertEquals(2, sentMessages.size)
        assertEquals(setOf("771000101", "771000102"), sentMessages.map { it.phone }.toSet())
        assertEquals(0, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))

        sentMessages.forEach(::confirmDelivery)
        val settled = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.SETTLED, settled.status)
        assertEquals(2, settled.entries.size)
        assertTrue(settled.entries.all { it.questionId == q.id })
        assertEquals(2, settled.awardedCount)

        // Out-of-window log now has 2 isolated entries (AFTER_END + BEFORE_START)
        val oowAll = ContestManager.outOfWindowEntries(context)
        assertEquals(2, oowAll.size)
        assertEquals(ContestOutOfWindowReason.AFTER_END, oowAll.first().reason)
        assertEquals("771000103", oowAll.first().phone)
    }

    @Test
    fun immediateStartScheduledQuestion_activatesImmediatelyAndSettlesAtEndTime() {
        val now = 1_750_100_000_000L
        val endAt = now + 20 * 60_000L
        CardStore.addCards(context, 250, "925000001", SimRouting.DEFAULT_SIM)
        seedPurchases("772000201", 10)

        val q = ContestManager.createScheduledQuestion(
            context = context,
            questionText = "سؤال فوري بوقت انتهاء محدد",
            correctAnswerRaw = "77",
            prizeCategory = 250,
            startsAtMillis = now - 60_000L,
            endsAtMillis = endAt,
            nowMillis = now
        )!!
        assertEquals(ContestQuestionStatus.ACTIVE, q.status)

        val ans = ContestManager.handleIncomingSms(context, "772000201", "ج 77", SimRouting.DEFAULT_SIM, 11, now + 30_000L)
        assertTrue(ans.accepted)
        assertEquals(q.id, ans.questionId)

        val summary = ContestManager.evaluateAndSettleExpired(context, endAt + 1_000L)
        assertEquals(1, summary.questionsEvaluated)
        assertEquals(1, summary.prizesSubmitted)
        confirmDelivery(sentMessages.single())
        assertEquals(ContestQuestionStatus.SETTLED, ContestManager.questions(context).single().status)
        assertEquals(0, CardStore.count(context, 250, SimRouting.DEFAULT_SIM))
    }

    @Test
    fun sequentialScheduledQuestions_routeAnswersByReceiptTimeWithoutMixing() {
        val t0 = 1_750_200_000_000L
        val q1Start = t0 + 10 * 60_000L
        val q1End = t0 + 20 * 60_000L
        val q2Start = t0 + 30 * 60_000L
        val q2End = t0 + 40 * 60_000L

        CardStore.addCards(context, 100, "100111111", SimRouting.DEFAULT_SIM)
        CardStore.addCards(context, 250, "250222222", SimRouting.DEFAULT_SIM)
        seedPurchases("773000301", 10)
        seedPurchases("773000302", 10)
        seedPurchases("773000303", 10)

        val q1 = ContestManager.createScheduledQuestion(
            context, "السؤال الأول", "11", 100, q1Start, q1End, nowMillis = t0
        )!!
        val q2 = ContestManager.createScheduledQuestion(
            context, "السؤال الثاني", "22", 250, q2Start, q2End, nowMillis = t0
        )!!

        // Answer arrives inside Q1 window -> auto-activates Q1 & links strictly to q1.id
        val r1 = ContestManager.handleIncomingSms(context, "773000301", "ج 11", SimRouting.DEFAULT_SIM, 11, q1Start + 60_000L)
        assertTrue(r1.accepted)
        assertEquals(q1.id, r1.questionId)

        // Answer arrives in gap between Q1 and Q2 -> settles Q1, records gap answer out-of-window
        val rGap = ContestManager.handleIncomingSms(context, "773000303", "ج 11", SimRouting.DEFAULT_SIM, 11, q1End + 60_000L)
        assertFalse(rGap.accepted)
        assertTrue(rGap.outOfWindow)
        assertEquals(1, sentMessages.size)
        assertEquals("773000301", sentMessages[0].phone)
        assertEquals(q1.id, sentMessages[0].questionId)
        confirmDelivery(sentMessages[0])

        // Answer arrives inside Q2 window -> auto-activates Q2 & links strictly to q2.id
        val r2 = ContestManager.handleIncomingSms(context, "773000302", "ج 22", SimRouting.DEFAULT_SIM, 11, q2Start + 60_000L)
        assertTrue(r2.accepted)
        assertEquals(q2.id, r2.questionId)

        // Settle Q2
        val s2 = ContestManager.evaluateAndSettleExpired(context, q2End + 1_000L)
        assertEquals(1, s2.questionsEvaluated)
        assertEquals(1, s2.prizesSubmitted)
        assertEquals(2, sentMessages.size)
        assertEquals("773000302", sentMessages[1].phone)
        assertEquals(q2.id, sentMessages[1].questionId)
        assertTrue(sentMessages[1].message.contains("250"))
        confirmDelivery(sentMessages[1])

        val all = ContestManager.questions(context).associateBy { it.id }
        assertEquals(1, all[q1.id]!!.entries.size)
        assertEquals("773000301", all[q1.id]!!.entries.single().phone)
        assertEquals(1, all[q2.id]!!.entries.size)
        assertEquals("773000302", all[q2.id]!!.entries.single().phone)
        assertEquals(1, ContestManager.outOfWindowEntries(context).size)
    }

    @Test
    fun stockShortageOnScheduledExpiry_logsReviewAndRetriesOnlyUnpaidWinner() {
        val t0 = 1_750_300_000_000L
        val startAt = t0 + 60_000L
        val endAt = t0 + 10 * 60_000L

        // Only 1 card for 2 winners
        CardStore.addCards(context, 100, "100555001", SimRouting.DEFAULT_SIM)
        seedPurchases("774000401", 10)
        seedPurchases("774000402", 10)

        val q = ContestManager.createScheduledQuestion(
            context, "سؤال نقص المخزون", "99", 100, startAt, endAt, nowMillis = t0
        )!!
        ContestManager.handleIncomingSms(context, "774000401", "ج 99", SimRouting.DEFAULT_SIM, 11, startAt + 10_000L)
        ContestManager.handleIncomingSms(context, "774000402", "ج 99", SimRouting.DEFAULT_SIM, 11, startAt + 20_000L)

        val firstSettle = ContestManager.evaluateAndSettleExpired(context, endAt + 1_000L)
        assertEquals(2, firstSettle.winnersFound)
        assertEquals(1, firstSettle.prizesSubmitted)
        assertEquals(1, firstSettle.outOfStockWinners)
        confirmDelivery(sentMessages.single())

        val afterFirst = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.ENDED, afterFirst.status)
        assertEquals(ContestEntryStatus.WINNER_AWARDED, afterFirst.entries.first { it.phone == "774000401" }.status)
        assertEquals(ContestEntryStatus.WINNER_NO_STOCK, afterFirst.entries.first { it.phone == "774000402" }.status)

        // Stock shortage recorded in OperationLog.review
        val reviewLogs = OperationLog.recent(context, limit = 50)
        assertTrue(reviewLogs.any { it.status == "REVIEW" && it.phone == "774000402" })

        // Restock 1 card and retry -> ONLY second winner gets paid; first winner NEVER double-paid
        CardStore.addCards(context, 100, "100555002", SimRouting.DEFAULT_SIM)
        val retry = ContestManager.retryPendingWinnerPrizes(context, q.id, endAt + 60_000L)
        assertEquals(1, retry.prizesSubmitted)
        assertEquals(2, sentMessages.size)
        assertEquals("774000402", sentMessages.last().phone)
        confirmDelivery(sentMessages.last())

        val finalQ = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.SETTLED, finalQ.status)
        assertEquals(2, finalQ.awardedCount)
        assertEquals(0, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))
    }

    @Test
    fun backupAndRestore_preservesScheduledQuestionsAndOutOfWindowEntries() {
        val t0 = System.currentTimeMillis()
        val startAt = t0 + 30 * 60_000L
        val endAt = t0 + 90 * 60_000L
        seedPurchases("775000501", 10)

        val q = ContestManager.createScheduledQuestion(
            context, "سؤال مجدول للنسخ الاحتياطي", "42", 100, startAt, endAt, nowMillis = t0
        )!!
        ContestManager.handleIncomingSms(context, "775000501", "ج 42", SimRouting.DEFAULT_SIM, 11, t0 + 5 * 60_000L)

        val zipFile = File(context.cacheDir, "contest_sched_backup.zip")
        BackupManager.createBackupToFile(context, zipFile)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)

        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_OUT_OF_WINDOW_FILE).delete()
        assertTrue(ContestManager.questions(context).isEmpty())
        assertTrue(ContestManager.outOfWindowEntries(context).isEmpty())

        val restored = BackupManager.restoreBackup(context, Uri.fromFile(zipFile))
        assertTrue(restored is BackupManager.Result.Success)

        val rq = ContestManager.questions(context).single()
        assertEquals(q.id, rq.id)
        assertEquals(ContestQuestionStatus.SCHEDULED, rq.status)
        assertEquals(startAt, rq.startsAtMillis)
        assertEquals(endAt, rq.endsAtMillis)
        assertTrue(rq.isScheduledMode)

        val roow = ContestManager.outOfWindowEntries(context).single()
        assertEquals("775000501", roow.phone)
        assertEquals(ContestOutOfWindowReason.BEFORE_START, roow.reason)
        assertEquals(q.id, roow.nearestQuestionId)
    }
}
