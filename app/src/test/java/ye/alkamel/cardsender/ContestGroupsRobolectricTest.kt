package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContestGroupsRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager
    private lateinit var notificationManager: NotificationManager

    private data class SentSms(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val questionId: String,
        val entryId: String
    )

    private val sentMessages = mutableListOf<SentSms>()
    private val notifiedQuestionIds = mutableListOf<String>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        sentMessages.clear()
        notifiedQuestionIds.clear()

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_GROUPS_FILE).delete()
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

        // Dual-SIM setup where system default SMS is intentionally SIM 2 (subId=22)
        // to prove contest prize SMS ALWAYS forces SIM 1 (slot 0, subId=11).
        val sim1Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("SIM 1")
            .setCarrierName("YemenMobile")
            .buildSubscriptionInfo()
        val sim2Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(22)
            .setSimSlotIndex(1)
            .setDisplayName("SIM 2")
            .setCarrierName("SABAFON")
            .buildSubscriptionInfo()
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)

        shadowOf(app).grantPermissions(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.POST_NOTIFICATIONS
        )

        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCategory(context, 250, SimRouting.SIM1)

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
        ContestStartNotification.notifierHook = { question ->
            notifiedQuestionIds.add(question.id)
        }
    }

    @After
    fun tearDown() {
        ContestPrizeSender.transport = DefaultContestPrizeTransport
        ContestStartNotification.notifierHook = null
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

    private fun localTimeMillis(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month1Based - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun `multiple independent groups coexist without overwriting each other or standalone questions`() {
        val baseNow = localTimeMillis(2026, 7, 10, 8, 0)

        // Standalone manual question created before any group
        val standalone = ContestManager.createQuestion(
            context = context,
            questionText = "سؤال فردي مستقل",
            correctAnswerRaw = "777",
            prizeCategory = 100,
            durationMinutes = 30,
            nowMillis = baseNow
        )
        assertNotNull(standalone)

        // Group A: 10:00-11:00 daily with 3 questions starting 2026-07-10
        val groupA = ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة الصباح",
            startDateKey = "2026-07-10",
            dailyStartMinuteOfDay = 10 * 60,
            dailyEndMinuteOfDay = 11 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "صباح 1", correctAnswerRaw = "101", prizeCategory = 100),
                ContestGroupQuestionDraft(questionText = "صباح 2", correctAnswerRaw = "102", prizeCategory = 100),
                ContestGroupQuestionDraft(questionText = "صباح 3", correctAnswerRaw = "103", prizeCategory = 250)
            ),
            nowMillis = baseNow
        )
        assertNotNull(groupA)

        // Group B: 14:00-15:00 daily with 3 questions starting 2026-07-10
        val groupB = ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة الظهيرة",
            startDateKey = "2026-07-10",
            dailyStartMinuteOfDay = 14 * 60,
            dailyEndMinuteOfDay = 15 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "ظهر 1", correctAnswerRaw = "201", prizeCategory = 100),
                ContestGroupQuestionDraft(questionText = "ظهر 2", correctAnswerRaw = "202", prizeCategory = 100),
                ContestGroupQuestionDraft(questionText = "ظهر 3", correctAnswerRaw = "203", prizeCategory = 250)
            ),
            nowMillis = baseNow
        )
        assertNotNull(groupB)

        // Both groups + all 6 scheduled group questions + 1 standalone question coexist
        assertEquals(2, ContestGroupManager.groups(context).size)
        val allAfterCreate = ContestManager.questions(context)
        assertEquals(7, allAfterCreate.size)
        assertEquals(3, allAfterCreate.count { it.groupId == groupA!!.id })
        assertEquals(3, allAfterCreate.count { it.groupId == groupB!!.id })
        assertTrue(allAfterCreate.any { it.id == standalone!!.id })

        // Pause Group B -> removes Group B's unstarted questions ONLY; Group A and standalone stay untouched
        val pausedB = ContestGroupManager.setGroupEnabled(context, groupB!!.id, enabled = false, nowMillis = baseNow)
        assertNotNull(pausedB)
        assertFalse(pausedB!!.enabled)
        assertEquals(3, ContestManager.questions(context).count { it.groupId == groupA!!.id })
        assertEquals(0, ContestManager.questions(context).count { it.groupId == groupB.id })
        assertTrue(ContestManager.questions(context).any { it.id == standalone!!.id })

        // Resume Group B -> re-materializes Group B's 3 questions cleanly
        val resumedB = ContestGroupManager.setGroupEnabled(context, groupB.id, enabled = true, nowMillis = baseNow)
        assertNotNull(resumedB)
        assertTrue(resumedB!!.enabled)
        assertEquals(3, ContestManager.questions(context).count { it.groupId == groupB.id })

        // Delete Group B -> Group A (3 questions) and standalone remain completely intact
        assertTrue(ContestGroupManager.deleteGroup(context, groupB.id, nowMillis = baseNow))
        assertEquals(1, ContestGroupManager.groups(context).size)
        assertEquals(groupA!!.id, ContestGroupManager.groups(context).first().id)
        assertEquals(3, ContestManager.questions(context).count { it.groupId == groupA.id })
        assertEquals(0, ContestManager.questions(context).count { it.groupId == groupB.id })
        assertTrue(ContestManager.questions(context).any { it.id == standalone!!.id })
    }

    @Test
    fun `daily group question activates at exact start time and fires one-time local start notification`() {
        val beforeStart = localTimeMillis(2026, 7, 11, 9, 30)
        val atStart = localTimeMillis(2026, 7, 11, 10, 0)
        val midWindow = localTimeMillis(2026, 7, 11, 10, 25)
        val afterEnd = localTimeMillis(2026, 7, 11, 11, 1)

        val group = ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة التنبيه",
            startDateKey = "2026-07-11",
            dailyStartMinuteOfDay = 10 * 60,
            dailyEndMinuteOfDay = 11 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "سؤال اليوم الأول", correctAnswerRaw = "555", prizeCategory = 100),
                ContestGroupQuestionDraft(questionText = "سؤال اليوم الثاني", correctAnswerRaw = "666", prizeCategory = 100)
            ),
            nowMillis = beforeStart
        )
        assertNotNull(group)

        // Before 10:00 -> both questions are SCHEDULED and zero notifications fired
        assertEquals(0, notifiedQuestionIds.size)
        ContestManager.evaluateAndSettleExpired(context, beforeStart)
        assertEquals(0, notifiedQuestionIds.size)
        assertEquals(0, shadowOf(notificationManager).allNotifications.size)

        // At 10:00 -> Day 1 activates and triggers ONE local start notification; Day 2 stays SCHEDULED
        val summaryStart = ContestManager.evaluateAndSettleExpired(context, atStart)
        assertEquals(1, summaryStart.questionsActivated)
        assertEquals(1, notifiedQuestionIds.size)
        assertEquals(1, shadowOf(notificationManager).allNotifications.size)

        val day1Question = ContestManager.questions(context).first { it.questionText == "سؤال اليوم الأول" }
        assertEquals(ContestQuestionStatus.ACTIVE, day1Question.status)
        assertTrue(day1Question.startNotificationSent)
        assertEquals(day1Question.id, notifiedQuestionIds.first())

        // Repeated evaluations during active window MUST NOT send a duplicate notification
        ContestManager.evaluateAndSettleExpired(context, midWindow)
        ContestManager.evaluateAndSettleExpired(context, midWindow + 60_000L)
        assertEquals(1, notifiedQuestionIds.size)

        // After 11:00 -> Day 1 settles; still only 1 notification sent for Day 1 (Day 2 hasn't started yet)
        ContestManager.evaluateAndSettleExpired(context, afterEnd)
        assertEquals(1, notifiedQuestionIds.size)
        val settledDay1 = ContestManager.questions(context).first { it.id == day1Question.id }
        assertEquals(ContestQuestionStatus.SETTLED, settledDay1.status)
    }

    @Test
    fun `daily groups enforce first-answer-only, one prize per day across groups, exact SMS template, SIM1 only, and stock shortage review retry`() {
        val tBeforeAll = localTimeMillis(2026, 7, 12, 9, 0)
        val tGroupAActive = localTimeMillis(2026, 7, 12, 10, 15)
        val tGroupAEnd = localTimeMillis(2026, 7, 12, 11, 1)
        val tGroupBActive = localTimeMillis(2026, 7, 12, 14, 15)
        val tGroupBEnd = localTimeMillis(2026, 7, 12, 15, 1)

        // Seed 3 eligible subscribers
        val winnerA = "777111001"
        val wrongInAWinInB = "777111002"
        val noStockWinnerB = "777111003"
        seedPurchases(winnerA, ContestManager.REQUIRED_TRANSFER_PURCHASES)
        seedPurchases(wrongInAWinInB, ContestManager.REQUIRED_TRANSFER_PURCHASES)
        seedPurchases(noStockWinnerB, ContestManager.REQUIRED_TRANSFER_PURCHASES)

        // Seed ONLY 2 cards of category 100 in SIM 1 stock (1 for Group A winner, 1 for Group B first winner, 0 left for second Group B winner)
        assertEquals(2, CardStore.addCards(context, 100, "910000101\n910000102", SimRouting.SIM1))

        // Create two independent groups running on the same day at different daily times
        ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة الصباح",
            startDateKey = "2026-07-12",
            dailyStartMinuteOfDay = 10 * 60,
            dailyEndMinuteOfDay = 11 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "سؤال الصباح", correctAnswerRaw = "1111", prizeCategory = 100)
            ),
            nowMillis = tBeforeAll
        )
        ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة العصر",
            startDateKey = "2026-07-12",
            dailyStartMinuteOfDay = 14 * 60,
            dailyEndMinuteOfDay = 15 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "سؤال العصر", correctAnswerRaw = "2222", prizeCategory = 100)
            ),
            nowMillis = tBeforeAll
        )

        // Activate Group A at 10:15
        ContestManager.evaluateAndSettleExpired(context, tGroupAActive)

        // winnerA sends correct first answer, then a follow-up answer -> follow-up must be DUPLICATE_IGNORED
        val r1 = ContestManager.handleIncomingSms(context, "+967777111001", "ج 1111", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupAActive)
        assertTrue(r1.handled)
        val r1Dup = ContestManager.handleIncomingSms(context, "777111001", "ج 9999", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupAActive + 10_000L)
        assertTrue(r1Dup.handled)

        // wrongInAWinInB sends WRONG first answer in Group A, then sends correct second answer -> must NOT win Group A!
        ContestManager.handleIncomingSms(context, wrongInAWinInB, "ج 0000", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupAActive + 20_000L)
        ContestManager.handleIncomingSms(context, wrongInAWinInB, "ج 1111", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupAActive + 30_000L)

        // Settle Group A at 11:01 -> ONLY winnerA wins 1 card via SIM 1 with exact congratulation text
        val summaryA = ContestManager.evaluateAndSettleExpired(context, tGroupAEnd)
        assertEquals(1, summaryA.winnersFound)
        assertEquals(1, summaryA.prizesSubmitted)
        assertEquals(1, sentMessages.size)
        val smsA = sentMessages.first()
        assertEquals(11, smsA.subscriptionId) // Strict SIM 1 (slot 0), NOT default SIM 2 (22)!
        assertEquals("🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: 910000101", smsA.message)
        confirmDelivery(smsA)

        // Verify duplicate ignored entries recorded on Group A question
        val qA = ContestManager.questions(context).first { it.questionText == "سؤال الصباح" }
        assertEquals(2, qA.duplicateIgnoredCount)
        assertEquals(1, qA.awardedCount)

        // Activate Group B at 14:15
        ContestManager.evaluateAndSettleExpired(context, tGroupBActive)

        // All 3 subscribers answer Group B correctly:
        // 1. winnerA -> already won today in Group A -> must be WINNER_ALREADY_AWARDED_TODAY (no second card!)
        // 2. wrongInAWinInB -> lost in Group A -> eligible to win in Group B! Gets 910000102
        // 3. noStockWinnerB -> eligible to win in Group B -> stock is now 0 -> WINNER_NO_STOCK + logged in OperationLog.review
        ContestManager.handleIncomingSms(context, winnerA, "ج 2222", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupBActive)
        ContestManager.handleIncomingSms(context, wrongInAWinInB, "ج 2222", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupBActive + 10_000L)
        ContestManager.handleIncomingSms(context, noStockWinnerB, "ج 2222", sim = SimRouting.SIM1, subscriptionId = 11, nowMillis = tGroupBActive + 20_000L)

        val summaryB = ContestManager.evaluateAndSettleExpired(context, tGroupBEnd)
        assertEquals(1, summaryB.skippedAlreadyAwardedToday)
        assertEquals(1, summaryB.prizesSubmitted)
        assertEquals(1, summaryB.outOfStockWinners)
        assertEquals(2, sentMessages.size)

        val smsB = sentMessages[1]
        assertEquals(11, smsB.subscriptionId)
        assertEquals(wrongInAWinInB, smsB.phone)
        assertEquals("🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: 910000102", smsB.message)
        confirmDelivery(smsB)

        // Verify stock shortage was clearly logged in review log
        val qB = ContestManager.questions(context).first { it.questionText == "سؤال العصر" }
        assertEquals(1, qB.alreadyAwardedTodayCount)
        assertTrue(qB.entries.any { it.phone == winnerA && it.status == ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY })
        assertTrue(qB.entries.any { it.phone == noStockWinnerB && it.status == ContestEntryStatus.WINNER_NO_STOCK })
        assertTrue(OperationLog.recent(context, limit = 50).any { it.phone == noStockWinnerB })

        // Restock 1 card and retry pending prizes -> noStockWinnerB receives 910000103 via SIM 1; winnerA still skipped
        assertEquals(1, CardStore.addCards(context, 100, "910000103", SimRouting.SIM1))
        val retrySummary = ContestManager.retryPendingWinnerPrizes(context, qB.id)
        assertEquals(1, retrySummary.prizesSubmitted)
        assertEquals(3, sentMessages.size)
        assertEquals(11, sentMessages[2].subscriptionId)
        assertEquals(noStockWinnerB, sentMessages[2].phone)
        assertEquals("🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: 910000103", sentMessages[2].message)
    }

    @Test
    fun `backup and restore preserves contest groups and scheduled group questions intact`() {
        val baseNow = localTimeMillis(2026, 7, 15, 9, 0)
        assertEquals(1, CardStore.addCards(context, 100, "910000999", SimRouting.SIM1))

        val created = ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة النسخ الاحتياطي",
            startDateKey = "2026-07-15",
            dailyStartMinuteOfDay = 20 * 60,
            dailyEndMinuteOfDay = 21 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "سؤال محفوظ 1", correctAnswerRaw = "301", prizeCategory = 100),
                ContestGroupQuestionDraft(questionText = "سؤال محفوظ 2", correctAnswerRaw = "302", prizeCategory = 250)
            ),
            nowMillis = baseNow
        )
        assertNotNull(created)

        val zipFile = File(context.cacheDir, "contest_groups_roundtrip.zip")
        BackupManager.createBackupToFile(context, zipFile)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)

        // Wipe local files completely
        File(context.filesDir, StorageConstants.CONTEST_GROUPS_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        assertEquals(0, ContestGroupManager.groups(context).size)
        assertEquals(0, ContestManager.questions(context).size)

        // Restore from ZIP
        val result = BackupManager.restoreBackup(context, Uri.fromFile(zipFile))
        assertTrue("Expected Success but got: $result", result is BackupManager.Result.Success)

        val restoredGroups = ContestGroupManager.groups(context)
        assertEquals(1, restoredGroups.size)
        assertEquals("مجموعة النسخ الاحتياطي", restoredGroups.first().name)
        assertEquals(20 * 60, restoredGroups.first().dailyStartMinuteOfDay)
        assertEquals(21 * 60, restoredGroups.first().dailyEndMinuteOfDay)
        assertEquals(2, restoredGroups.first().items.size)

        val restoredQuestions = ContestManager.questions(context)
        assertEquals(2, restoredQuestions.size)
        assertTrue(restoredQuestions.all { it.groupId == created!!.id && it.groupName == "مجموعة النسخ الاحتياطي" })
    }
}
