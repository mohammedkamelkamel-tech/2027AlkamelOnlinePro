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
        assertEquals(2, settled.acceptedCount)
        assertEquals(1, settled.duplicateIgnoredCount)
        assertEquals(3, settled.entries.size)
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

    @Test
    fun firstAnswerWrongThenCorrect_sameNormalizedPhone_notAwardedAndDuplicateLogged() {
        val base = 1_750_500_000_000L
        val startAt = base
        val endAt = base + 30 * 60_000L

        CardStore.addCards(context, 100, "960000001\n960000002", SimRouting.DEFAULT_SIM)
        seedPurchases("776000601", 12)

        val q = ContestManager.createScheduledQuestion(
            context = context,
            questionText = "متى انتهت الحرب العالمية الثانية؟",
            correctAnswerRaw = "1945",
            prizeCategory = 100,
            startsAtMillis = startAt,
            endsAtMillis = endAt,
            nowMillis = base
        )!!

        // 1) First answer is WRONG (sent with +967 prefix and spaces)
        val firstWrong = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "+967 776000601",
            rawBody = "ج 1944",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 10_000L
        )
        assertTrue(firstWrong.handled)
        assertTrue(firstWrong.accepted)
        assertFalse(firstWrong.duplicateIgnored)

        // 2) Second answer is CORRECT (sent with 00967 prefix) -> MUST be logged as DUPLICATE_IGNORED
        val secondCorrect = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "00967776000601",
            rawBody = "ج 1945",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 20_000L
        )
        assertTrue(secondCorrect.handled)
        assertFalse(secondCorrect.accepted)
        assertTrue(secondCorrect.duplicateIgnored)

        // 3) Third answer is CORRECT (sent as 9-digit local) -> ALSO DUPLICATE_IGNORED
        val thirdCorrect = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "776000601",
            rawBody = "ج 1945",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 30_000L
        )
        assertTrue(thirdCorrect.handled)
        assertFalse(thirdCorrect.accepted)
        assertTrue(thirdCorrect.duplicateIgnored)

        // Settle after expiry -> ZERO winners, ZERO cards dispensed!
        val summary = ContestManager.evaluateAndSettleExpired(context, endAt + 1_000L)
        assertEquals(1, summary.questionsEvaluated)
        assertEquals(0, summary.winnersFound)
        assertEquals(0, summary.prizesSubmitted)
        assertEquals(0, sentMessages.size)
        assertEquals(2, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))

        val settled = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.SETTLED, settled.status)
        assertEquals(1, settled.acceptedCount)
        assertEquals(2, settled.duplicateIgnoredCount)
        assertEquals(0, settled.winnersCount)
        assertEquals(3, settled.entries.size)

        val primary = settled.entries.first { !it.isDuplicateIgnored }
        assertEquals("1944", primary.parsedAnswer)
        assertEquals(ContestEntryStatus.WRONG_ANSWER, primary.status)

        val duplicates = settled.entries.filter { it.isDuplicateIgnored }
        assertEquals(2, duplicates.size)
        assertTrue(duplicates.all { it.status == ContestEntryStatus.DUPLICATE_IGNORED && it.note.contains("1944") })
    }

    @Test
    fun firstAnswerCorrectThenWrongAndCorrect_sameNormalizedPhone_awardedOnceOnly() {
        val base = 1_750_600_000_000L
        val startAt = base
        val endAt = base + 30 * 60_000L

        CardStore.addCards(context, 100, "970000001\n970000002", SimRouting.DEFAULT_SIM)
        seedPurchases("776000602", 15)

        val q = ContestManager.createScheduledQuestion(
            context = context,
            questionText = "كم عدد شهور السنة؟",
            correctAnswerRaw = "12",
            prizeCategory = 100,
            startsAtMillis = startAt,
            endsAtMillis = endAt,
            nowMillis = base
        )!!

        // 1) First answer is CORRECT (sent with leading 0)
        val firstRight = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "0776000602",
            rawBody = "ج 12",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 10_000L
        )
        assertTrue(firstRight.accepted)
        assertFalse(firstRight.duplicateIgnored)

        // 2) Follow-up WRONG answer (+967) -> logged as DUPLICATE_IGNORED, does NOT cancel win
        val followWrong = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "+967776000602",
            rawBody = "ج 10",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 20_000L
        )
        assertFalse(followWrong.accepted)
        assertTrue(followWrong.duplicateIgnored)

        // 3) Follow-up CORRECT answer -> logged as DUPLICATE_IGNORED, does NOT grant 2nd card
        val followRight = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "776000602",
            rawBody = "ج 12",
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            nowMillis = startAt + 30_000L
        )
        assertFalse(followRight.accepted)
        assertTrue(followRight.duplicateIgnored)

        // Settle after expiry -> EXACTLY ONE winner, EXACTLY ONE prize card sent & deducted!
        val summary = ContestManager.evaluateAndSettleExpired(context, endAt + 1_000L)
        assertEquals(1, summary.winnersFound)
        assertEquals(1, summary.prizesSubmitted)
        assertEquals(1, sentMessages.size)
        assertEquals("776000602", sentMessages.single().phone)
        confirmDelivery(sentMessages.single())

        assertEquals(1, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))

        val settled = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.SETTLED, settled.status)
        assertEquals(1, settled.acceptedCount)
        assertEquals(2, settled.duplicateIgnoredCount)
        assertEquals(1, settled.winnersCount)
        assertEquals(1, settled.awardedCount)
        assertEquals(ContestEntryStatus.WINNER_AWARDED, settled.entries.first { !it.isDuplicateIgnored }.status)
        assertEquals(2, settled.entries.count { it.status == ContestEntryStatus.DUPLICATE_IGNORED })
    }

    @Test
    fun threeQuestionsSameDay_winnerOnQ1GetsNoExtraPrizeOnQ2AndQ3_loserOnQ1CanWinOnQ2() {
        val dayCal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, 2026)
            set(java.util.Calendar.MONTH, java.util.Calendar.JUNE)
            set(java.util.Calendar.DAY_OF_MONTH, 15)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        fun atTime(hour: Int, minute: Int): Long {
            val c = dayCal.clone() as java.util.Calendar
            c.set(java.util.Calendar.HOUR_OF_DAY, hour)
            c.set(java.util.Calendar.MINUTE, minute)
            return c.timeInMillis
        }

        val morningCreate = atTime(8, 0)
        val q1Start = atTime(10, 0); val q1End = atTime(10, 30)
        val q2Start = atTime(12, 0); val q2End = atTime(12, 30)
        val q3Start = atTime(14, 0); val q3End = atTime(14, 30)

        CardStore.addCards(
            context, 100,
            "980000001\n980000002\n980000003\n980000004\n980000005",
            SimRouting.DEFAULT_SIM
        )
        seedPurchases("777000701", 12) // Contestant A
        seedPurchases("777000702", 12) // Contestant B
        seedPurchases("777000703", 12) // Contestant C

        val q1 = ContestManager.createScheduledQuestion(
            context, "السؤال الأول في اليوم", "11", 100, q1Start, q1End, nowMillis = morningCreate
        )!!
        val q2 = ContestManager.createScheduledQuestion(
            context, "السؤال الثاني في اليوم", "22", 100, q2Start, q2End, nowMillis = morningCreate
        )!!
        val q3 = ContestManager.createScheduledQuestion(
            context, "السؤال الثالث في اليوم", "33", 100, q3Start, q3End, nowMillis = morningCreate
        )!!

        // --- Q1 (10:00 - 10:30): A right, B wrong, C wrong ---
        ContestManager.handleIncomingSms(context, "777000701", "ج 11", SimRouting.DEFAULT_SIM, 11, q1Start + 5_000L)
        ContestManager.handleIncomingSms(context, "777000702", "ج 99", SimRouting.DEFAULT_SIM, 11, q1Start + 6_000L)
        ContestManager.handleIncomingSms(context, "777000703", "ج 88", SimRouting.DEFAULT_SIM, 11, q1Start + 7_000L)

        val settle1 = ContestManager.evaluateAndSettleExpired(context, q1End + 1_000L)
        assertEquals(1, settle1.questionsEvaluated)
        assertEquals(1, settle1.winnersFound)
        assertEquals(1, settle1.prizesSubmitted)
        assertEquals(0, settle1.skippedAlreadyAwardedToday)
        assertEquals(1, sentMessages.size)
        assertEquals("777000701", sentMessages.last().phone)
        confirmDelivery(sentMessages.last())

        assertTrue(ContestManager.hasWonPrizeOnDay(context, "+967777000701", q1End + 5_000L))
        assertFalse(ContestManager.hasWonPrizeOnDay(context, "777000702", q1End + 5_000L))

        // --- Q2 (12:00 - 12:30): A right (+967 format), B right (allowed since wrong on Q1!), C wrong ---
        ContestManager.handleIncomingSms(context, "+967777000701", "ج 22", SimRouting.DEFAULT_SIM, 11, q2Start + 5_000L)
        ContestManager.handleIncomingSms(context, "0777000702", "ج 22", SimRouting.DEFAULT_SIM, 11, q2Start + 6_000L)
        ContestManager.handleIncomingSms(context, "777000703", "ج 77", SimRouting.DEFAULT_SIM, 11, q2Start + 7_000L)

        val settle2 = ContestManager.evaluateAndSettleExpired(context, q2End + 1_000L)
        assertEquals(1, settle2.questionsEvaluated)
        assertEquals(1, settle2.winnersFound)
        assertEquals(1, settle2.prizesSubmitted)
        assertEquals(1, settle2.skippedAlreadyAwardedToday)
        assertEquals(2, sentMessages.size)
        assertEquals("777000702", sentMessages.last().phone)
        confirmDelivery(sentMessages.last())

        // --- Q3 (14:00 - 14:30): A right (00967 format), B right (+967 format), C right (wins!) ---
        ContestManager.handleIncomingSms(context, "00967 777000701", "ج 33", SimRouting.DEFAULT_SIM, 11, q3Start + 5_000L)
        ContestManager.handleIncomingSms(context, "+967 777000702", "ج 33", SimRouting.DEFAULT_SIM, 11, q3Start + 6_000L)
        ContestManager.handleIncomingSms(context, "777000703", "ج 33", SimRouting.DEFAULT_SIM, 11, q3Start + 7_000L)

        val settle3 = ContestManager.evaluateAndSettleExpired(context, q3End + 1_000L)
        assertEquals(1, settle3.questionsEvaluated)
        assertEquals(1, settle3.winnersFound)
        assertEquals(1, settle3.prizesSubmitted)
        assertEquals(2, settle3.skippedAlreadyAwardedToday)
        assertEquals(3, sentMessages.size)
        assertEquals("777000703", sentMessages.last().phone)
        confirmDelivery(sentMessages.last())

        // Verify exact stock: 5 initially - 3 awarded (1 each for A, B, C) = 2 remaining
        assertEquals(2, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))

        val all = ContestManager.questions(context).associateBy { it.id }
        val sq1 = all[q1.id]!!
        val sq2 = all[q2.id]!!
        val sq3 = all[q3.id]!!

        assertEquals(ContestQuestionStatus.SETTLED, sq1.status)
        assertEquals(ContestQuestionStatus.SETTLED, sq2.status)
        assertEquals(ContestQuestionStatus.SETTLED, sq3.status)

        // Q1 statuses
        assertEquals(ContestEntryStatus.WINNER_AWARDED, sq1.entries.first { it.phone == "777000701" }.status)
        assertEquals(ContestEntryStatus.WRONG_ANSWER, sq1.entries.first { it.phone == "777000702" }.status)
        assertEquals(ContestEntryStatus.WRONG_ANSWER, sq1.entries.first { it.phone == "777000703" }.status)

        // Q2 statuses: A capped, B awarded, C wrong
        assertEquals(1, sq2.alreadyAwardedTodayCount)
        assertEquals(ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY, sq2.entries.first { it.phone == "777000701" }.status)
        assertEquals("", sq2.entries.first { it.phone == "777000701" }.prizeCard)
        assertEquals(ContestEntryStatus.WINNER_AWARDED, sq2.entries.first { it.phone == "777000702" }.status)
        assertEquals(ContestEntryStatus.WRONG_ANSWER, sq2.entries.first { it.phone == "777000703" }.status)

        // Q3 statuses: A & B capped, C awarded
        assertEquals(2, sq3.alreadyAwardedTodayCount)
        assertEquals(ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY, sq3.entries.first { it.phone == "777000701" }.status)
        assertEquals(ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY, sq3.entries.first { it.phone == "777000702" }.status)
        assertEquals(ContestEntryStatus.WINNER_AWARDED, sq3.entries.first { it.phone == "777000703" }.status)
    }

    @Test
    fun nextCalendarDay_resetsDailyPrizeCapForPreviousDayWinner() {
        val day1Cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, 2026)
            set(java.util.Calendar.MONTH, java.util.Calendar.JULY)
            set(java.util.Calendar.DAY_OF_MONTH, 10)
            set(java.util.Calendar.HOUR_OF_DAY, 11)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val day1Start = day1Cal.timeInMillis
        val day1End = day1Start + 30 * 60_000L

        val day2Start = day1Start + 24 * 60 * 60_000L
        val day2End = day2Start + 30 * 60_000L

        CardStore.addCards(context, 100, "990000001\n990000002", SimRouting.DEFAULT_SIM)
        seedPurchases("777000710", 12)

        val qDay1 = ContestManager.createScheduledQuestion(
            context, "سؤال اليوم الأول", "55", 100, day1Start, day1End, nowMillis = day1Start
        )!!
        ContestManager.handleIncomingSms(context, "777000710", "ج 55", SimRouting.DEFAULT_SIM, 11, day1Start + 5_000L)
        val s1 = ContestManager.evaluateAndSettleExpired(context, day1End + 1_000L)
        assertEquals(1, s1.prizesSubmitted)
        confirmDelivery(sentMessages.last())

        // Next calendar day: contestant is eligible to win again
        assertFalse(ContestManager.hasWonPrizeOnDay(context, "777000710", day2Start + 5_000L))

        val qDay2 = ContestManager.createScheduledQuestion(
            context, "سؤال اليوم الثاني", "66", 100, day2Start, day2End, nowMillis = day2Start
        )!!
        ContestManager.handleIncomingSms(context, "+967777000710", "ج 66", SimRouting.DEFAULT_SIM, 11, day2Start + 5_000L)
        val s2 = ContestManager.evaluateAndSettleExpired(context, day2End + 1_000L)
        assertEquals(1, s2.winnersFound)
        assertEquals(1, s2.prizesSubmitted)
        assertEquals(0, s2.skippedAlreadyAwardedToday)
        assertEquals(2, sentMessages.size)
        confirmDelivery(sentMessages.last())

        val all = ContestManager.questions(context).associateBy { it.id }
        assertEquals(ContestEntryStatus.WINNER_AWARDED, all[qDay1.id]!!.entries.single().status)
        assertEquals(ContestEntryStatus.WINNER_AWARDED, all[qDay2.id]!!.entries.single().status)
        assertEquals(0, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))
    }

    @Test
    fun sameDayRetryAfterWinningLaterQuestion_doesNotDoubleAward() {
        val dayCal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, 2026)
            set(java.util.Calendar.MONTH, java.util.Calendar.AUGUST)
            set(java.util.Calendar.DAY_OF_MONTH, 20)
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val q1Start = dayCal.timeInMillis
        val q1End = q1Start + 30 * 60_000L
        val q2Start = q1Start + 2 * 60 * 60_000L
        val q2End = q2Start + 30 * 60_000L

        // No 100-riyal stock initially for Q1, but 250-riyal stock exists for Q2
        CardStore.addCards(context, 250, "250999001", SimRouting.DEFAULT_SIM)
        seedPurchases("777000720", 12)

        val q1 = ContestManager.createScheduledQuestion(
            context, "سؤال بدون مخزون مؤقتاً", "70", 100, q1Start, q1End, nowMillis = q1Start
        )!!
        ContestManager.handleIncomingSms(context, "777000720", "ج 70", SimRouting.DEFAULT_SIM, 11, q1Start + 5_000L)
        val settle1 = ContestManager.evaluateAndSettleExpired(context, q1End + 1_000L)
        assertEquals(1, settle1.outOfStockWinners)
        assertEquals(0, settle1.prizesSubmitted)

        // Contestant did NOT receive a card on Q1, so they CAN win Q2 on the same day
        val q2 = ContestManager.createScheduledQuestion(
            context, "سؤال لاحق بمخزون متاح", "80", 250, q2Start, q2End, nowMillis = q2Start
        )!!
        ContestManager.handleIncomingSms(context, "777000720", "ج 80", SimRouting.DEFAULT_SIM, 11, q2Start + 5_000L)
        val settle2 = ContestManager.evaluateAndSettleExpired(context, q2End + 1_000L)
        assertEquals(1, settle2.prizesSubmitted)
        assertEquals(1, sentMessages.size)
        confirmDelivery(sentMessages.single())

        // Now restock 100-riyal cards and retry Q1 -> MUST recognize contestant already won today and NOT send 2nd card!
        CardStore.addCards(context, 100, "100999001", SimRouting.DEFAULT_SIM)
        val retry = ContestManager.retryPendingWinnerPrizes(context, q1.id, q2End + 60_000L)
        assertEquals(0, retry.prizesSubmitted)
        assertEquals(1, retry.skippedAlreadyAwardedToday)
        assertEquals(1, sentMessages.size)
        assertEquals(1, CardStore.count(context, 100, SimRouting.DEFAULT_SIM))

        val rq1 = ContestManager.questions(context).first { it.id == q1.id }
        assertEquals(ContestQuestionStatus.SETTLED, rq1.status)
        assertEquals(ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY, rq1.entries.single().status)
    }

    @Test
    fun contestPrizeSms_matchesExactTemplateWithIntactEmojiSinglePartAndSim1Only() {
        // Even if regular sales template is customized with price & support phone,
        // contest prize SMS MUST strictly use the dedicated contest congratulation template.
        context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putString("template_sim1", "مبيعات {السعر} ريال دعم 770000000\nالكرت:")
            .commit()

        val card = "9876543210"
        val message = ContestPrizeSender.buildPrizeMessage(context, prizeCategory = 250, card = card, sim = SimRouting.SIM1)

        assertEquals(
            "🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: 9876543210",
            message
        )
        assertFalse("Must not contain price", message.contains("250"))
        assertFalse("Must not contain currency", message.contains("ريال"))
        assertFalse("Must not contain support phone", message.contains("770000000"))
        assertEquals("Leading 🎉 emoji must be intact", 0x1F389, message.codePointAt(0))
        assertTrue("Message length (${message.length}) must fit in single UCS-2 SMS (<= 70)", message.length <= 70)

        val smsManager = SimRouting.smsManagerForSim1(context, SimRouting.resolveForSending(context))
        val parts = smsManager.divideMessage(message)
        assertEquals("Contest prize SMS must be sent as a single unsplit SMS", 1, parts.size)
        assertEquals(message, parts.single())
    }
}
