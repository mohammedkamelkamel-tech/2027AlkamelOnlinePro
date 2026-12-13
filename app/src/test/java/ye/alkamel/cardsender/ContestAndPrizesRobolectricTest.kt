package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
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
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContestAndPrizesRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    private data class SentContestSms(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val questionId: String,
        val entryId: String
    )

    private val sentMessages = mutableListOf<SentContestSms>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        sentMessages.clear()

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()

        listOf(
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_CONTEST_SMS_PARTS,
            StorageConstants.PREF_WALLET_SMS_PARTS,
            StorageConstants.PREF_SETTINGS
        ).forEach { pref ->
            context.getSharedPreferences(pref, Context.MODE_PRIVATE).edit().clear().commit()
        }
        AppNotificationCenter.clearReadState(context)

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
                sentMessages.add(SentContestSms(phone, message, subscriptionId, questionId, entryId))
                return CardSendResult(true)
            }
        }
    }

    @After
    fun tearDown() {
        ContestPrizeSender.transport = DefaultContestPrizeTransport
        AlKamelBackgroundService.cancelContestExpiryWake()
    }

    private fun seedTransferPurchases(phone: String, count: Int) {
        repeat(count) {
            SaleCounter.recordConfirmed(context, phone)
        }
    }

    private fun confirmPrizeDelivery(sms: SentContestSms, resultCode: Int = Activity.RESULT_OK) {
        val receiver = ContestPrizeSentReceiver()
        val intent = Intent(context, ContestPrizeSentReceiver::class.java).apply {
            action = "${StorageConstants.ACTION_PREFIX}.CONTEST_PRIZE_SENT.${sms.entryId}.0"
            putExtra(ContestPrizeSentReceiver.EXTRA_QUESTION_ID, sms.questionId)
            putExtra(ContestPrizeSentReceiver.EXTRA_ENTRY_ID, sms.entryId)
            putExtra(ContestPrizeSentReceiver.EXTRA_PART_INDEX, 0)
            putExtra(ContestPrizeSentReceiver.EXTRA_PART_COUNT, 1)
        }
        receiver.handleSentCallback(context, sms.questionId, sms.entryId, 0, 1, resultCode)
    }

    private fun createNumericDeliverPdu(numericPhone: String, body: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x00) // SMSC length = 0
        out.write(0x04) // SMS-DELIVER

        // Numeric Originating Address in semi-octet BCD (TON=unknown/national -> 0x81)
        val digits = numericPhone.filter(Char::isDigit)
        out.write(digits.length)
        out.write(0x81)
        var i = 0
        while (i < digits.length) {
            val d1 = digits[i] - '0'
            val d2 = if (i + 1 < digits.length) digits[i + 1] - '0' else 0x0F
            out.write((d2 shl 4) or d1)
            i += 2
        }

        out.write(0x00) // PID
        out.write(0x08) // DCS = UCS-2 (UTF-16BE)
        out.write(byteArrayOf(0x62, 0x21, 0x10, 0x21, 0x00, 0x00, 0x21)) // SCTS

        val ucs2 = body.toByteArray(Charsets.UTF_16BE)
        out.write(ucs2.size)
        out.write(ucs2)
        return out.toByteArray()
    }

    @Test
    fun strictAnswerParser_acceptsOnlyJeemPlusDigits() {
        assertEquals("1945", ContestManager.parseContestAnswer("ج 1945"))
        assertEquals("1945", ContestManager.parseContestAnswer("ج1945"))
        assertEquals("1945", ContestManager.parseContestAnswer("ج ١٩٤٥"))
        assertEquals("1945", ContestManager.parseContestAnswer("ج: 1945"))
        assertEquals("1945", ContestManager.parseContestAnswer("  ج - ١٩٤٥  "))
        assertEquals("2026", ContestManager.parseContestAnswer("ج.2026"))

        // Bare numbers without «ج» or mixed/non-numeric messages MUST be ignored
        assertNull(ContestManager.parseContestAnswer("1945"))
        assertNull(ContestManager.parseContestAnswer("١٩٤٥"))
        assertNull(ContestManager.parseContestAnswer("ج حرب"))
        assertNull(ContestManager.parseContestAnswer("ج 1945 ميلادي"))
        assertNull(ContestManager.parseContestAnswer("الإجابة ج 1945"))
        assertNull(ContestManager.parseContestAnswer("سلفني"))
        assertNull(ContestManager.parseContestAnswer(""))
    }

    @Test
    fun eligibilityAndHolding_rejectsUnderTenPurchasesAndHoldsUntilExpiry() {
        val now = 1_700_000_000_000L
        CardStore.addCards(context, 100, listOf("100111222", "100111223").joinToString("\n"), SimRouting.SIM1)

        val q = ContestManager.createQuestion(
            context = context,
            questionText = "متى انتهت الحرب العالمية الثانية؟",
            correctAnswerRaw = "1945",
            prizeCategory = 100,
            durationMinutes = 30,
            sim = SimRouting.SIM1,
            nowMillis = now
        )
        assertNotNull(q)

        // Subscriber A has 9 transfer purchases -> NOT eligible
        seedTransferPurchases("771000009", 9)
        val resIneligible = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000009",
            rawBody = "ج 1945",
            sim = SimRouting.SIM1,
            subscriptionId = 11,
            nowMillis = now + 10_000L
        )
        assertTrue(resIneligible.handled)
        assertFalse(resIneligible.accepted)

        // Subscriber B has 10 transfer purchases -> eligible & held in waiting
        seedTransferPurchases("771000010", 10)
        val resEligible = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000010",
            rawBody = "ج ١٩٤٥",
            sim = SimRouting.SIM1,
            subscriptionId = 11,
            nowMillis = now + 20_000L
        )
        assertTrue(resEligible.handled)
        assertTrue(resEligible.accepted)

        // Duplicate answer from Subscriber B is ignored (max 1 accepted entry per question)
        val resDup = ContestManager.handleIncomingSms(
            context = context,
            senderRaw = "771000010",
            rawBody = "ج 1946",
            sim = SimRouting.SIM1,
            subscriptionId = 11,
            nowMillis = now + 30_000L
        )
        assertTrue(resDup.handled)
        assertFalse(resDup.accepted)

        // Before expiry: ZERO prize SMS sent, stock untouched, eligible answer stays WAITING_EVALUATION
        val earlyCheck = ContestManager.evaluateAndSettleExpired(context, now + 60_000L)
        assertEquals(0, earlyCheck.questionsEvaluated)
        assertEquals(0, sentMessages.size)
        assertEquals(2, CardStore.count(context, 100, SimRouting.SIM1))

        val stored = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.ACTIVE, stored.status)
        assertEquals(1, stored.acceptedCount)
        assertEquals(1, stored.rejectedIneligibleCount)
        assertEquals("1945", stored.entries.first { it.phone == "771000010" }.parsedAnswer)
    }

    @Test
    fun automaticSettlementOnExpiry_awardsAllQualifiedWinnersWithOfficialFormat() {
        val now = 1_700_100_000_000L
        val cards = listOf("500100001", "500100002", "500100003", "500100004")
        CardStore.addCards(context, 100, cards.joinToString("\n"), SimRouting.SIM1)

        val q = ContestManager.createQuestion(
            context = context,
            questionText = "متى انتهت الحرب العالمية الثانية؟",
            correctAnswerRaw = "١٩٤٥",
            prizeCategory = 100,
            durationMinutes = 15,
            sim = SimRouting.SIM1,
            nowMillis = now
        )!!
        assertEquals("1945", q.correctAnswer)

        // 3 eligible winners, 1 eligible wrong answer, 1 ineligible correct answer
        val winners = listOf("771111101", "771111102", "771111103")
        winners.forEachIndexed { idx, phone ->
            seedTransferPurchases(phone, 10 + idx)
            ContestManager.handleIncomingSms(context, phone, "ج 1945", SimRouting.SIM1, 11, now + 1000L * (idx + 1))
        }
        seedTransferPurchases("771111104", 12)
        ContestManager.handleIncomingSms(context, "771111104", "ج 1944", SimRouting.SIM1, 11, now + 5000L)

        seedTransferPurchases("771111105", 8) // < 10 -> ineligible!
        ContestManager.handleIncomingSms(context, "771111105", "ج 1945", SimRouting.SIM1, 11, now + 6000L)

        // Expire duration and trigger automatic evaluation
        val afterExpiry = now + 15 * 60_000L + 1000L
        val summary = ContestManager.evaluateAndSettleExpired(context, afterExpiry)

        assertEquals(1, summary.questionsEvaluated)
        assertEquals(3, summary.winnersFound)
        assertEquals(3, summary.prizesSubmitted)
        assertEquals(0, summary.outOfStockWinners)
        assertEquals(3, sentMessages.size)
        assertEquals(winners.toSet(), sentMessages.map { it.phone }.toSet())

        // Verify exact official contest prize format, intact 🎉 emoji, single-part SMS, and distinct cards
        val awardedCards = mutableSetOf<String>()
        val smsMgr = SimRouting.smsManagerForSim1(context, SimRouting.resolveForSending(context))
        sentMessages.forEach { sms ->
            assertEquals(11, sms.subscriptionId)
            val expectedPrefix = "🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: "
            assertTrue(
                "Prize SMS must match official contest format: ${sms.message}",
                sms.message.startsWith(expectedPrefix)
            )
            assertFalse("Prize SMS must not include price", sms.message.contains("ريال"))
            assertEquals("🎉 emoji surrogate pair must stay intact", 0x1F389, sms.message.codePointAt(0))
            assertTrue("Standard card prize SMS must fit in single 70-char UCS-2 SMS", sms.message.length <= 70)
            assertEquals("Prize SMS must not be split into multiple parts", 1, smsMgr.divideMessage(sms.message).size)
            val cardNum = sms.message.substringAfter(expectedPrefix).trim()
            assertTrue(cardNum in cards)
            assertTrue("Each winner must get a distinct card", awardedCards.add(cardNum))
            confirmPrizeDelivery(sms, Activity.RESULT_OK)
        }

        // Remaining stock should be 4 - 3 = 1
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))

        // Question transitions to SETTLED with 3 awarded winners
        val settled = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.SETTLED, settled.status)
        assertEquals(3, settled.awardedCount)
        assertEquals(3, settled.winnersCount)
        assertEquals(ContestEntryStatus.WRONG_ANSWER, settled.entries.first { it.phone == "771111104" }.status)
        assertEquals(ContestEntryStatus.REJECTED_INELIGIBLE, settled.entries.first { it.phone == "771111105" }.status)

        // Prize cards must NOT inflate paid SaleCounter!
        assertEquals(10, SaleCounter.count(context, "771111101"))
        assertEquals(11, SaleCounter.count(context, "771111102"))
        assertEquals(12, SaleCounter.count(context, "771111103"))

        // Documented in OperationLog and AppNotificationCenter
        val ops = OperationLog.recent(context, limit = 50)
        assertEquals(3, ops.count { it.status == "SUCCESS" && it.error.contains("فائز بالمسابقة") })
        val notifItems = AppNotificationCenter.loadAll(context)
        assertTrue(notifItems.any { it.category == NotificationCategory.CONTESTS && it.title.contains("فائز بالمسابقة") })
    }

    @Test
    fun closedUiSmsReceiver_capturesContestAnswerPduAndSettlesInBackground() {
        val now = System.currentTimeMillis()
        CardStore.addCards(context, 250, "250999888", SimRouting.SIM1)
        seedTransferPurchases("772222222", 10)

        val q = ContestManager.createQuestion(
            context = context,
            questionText = "كم عدد شهور السنة؟",
            correctAnswerRaw = "12",
            prizeCategory = 250,
            durationMinutes = 10,
            sim = SimRouting.SIM1,
            nowMillis = now
        )!!

        // Incoming real GSM PDU while app UI is completely closed (no Activity)
        val pdu = createNumericDeliverPdu("772222222", "ج 12")
        val smsIntent = Intent("android.provider.Telephony.SMS_RECEIVED").apply {
            putExtra("pdus", arrayOf<Any>(pdu))
            putExtra("format", "3gpp")
            putExtra("subscription", 11)
            putExtra("android.telephony.extra.SLOT_INDEX", 0)
        }
        SmsReceiver().onReceive(context, smsIntent)

        // Bare number without «ج» must NOT be captured
        val barePdu = createNumericDeliverPdu("772222222", "12")
        val bareIntent = Intent("android.provider.Telephony.SMS_RECEIVED").apply {
            putExtra("pdus", arrayOf<Any>(barePdu))
            putExtra("format", "3gpp")
            putExtra("subscription", 11)
        }
        SmsReceiver().onReceive(context, bareIntent)

        val beforeExpiry = ContestManager.questions(context).single()
        assertEquals(1, beforeExpiry.entries.size)
        assertEquals("772222222", beforeExpiry.entries.single().phone)
        assertEquals(ContestEntryStatus.WAITING_EVALUATION, beforeExpiry.entries.single().status)
        assertEquals(0, sentMessages.size)

        // Background settlement upon expiry
        val summary = ContestManager.evaluateAndSettleExpired(context, q.endsAtMillis + 500L)
        assertEquals(1, summary.winnersFound)
        assertEquals(1, summary.prizesSubmitted)
        confirmPrizeDelivery(sentMessages.single(), Activity.RESULT_OK)

        val settled = ContestManager.questions(context).single()
        assertEquals(ContestQuestionStatus.SETTLED, settled.status)
        assertEquals("250999888", settled.entries.single().prizeCard)
    }

    @Test
    fun backupAndRestore_preservesContestsEntriesAndWinners() {
        val now = 1_700_200_000_000L
        CardStore.addCards(context, 100, "777100001\n777100002", SimRouting.SIM1)
        seedTransferPurchases("773333333", 11)

        val q = ContestManager.createQuestion(
            context = context,
            questionText = "كم عدد أركان الإسلام؟",
            correctAnswerRaw = "5",
            prizeCategory = 100,
            durationMinutes = 5,
            sim = SimRouting.SIM1,
            nowMillis = now
        )!!
        ContestManager.handleIncomingSms(context, "773333333", "ج 5", SimRouting.SIM1, 11, now + 1000L)
        ContestManager.evaluateAndSettleExpired(context, now + 6 * 60_000L)
        confirmPrizeDelivery(sentMessages.single(), Activity.RESULT_OK)

        // Create full backup ZIP
        val zipFile = File(context.cacheDir, "contest_backup_test.zip")
        BackupManager.createBackupToFile(context, zipFile)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)

        // Wipe local contest data completely
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        assertTrue(ContestManager.questions(context).isEmpty())

        // Restore backup and verify full fidelity
        val restoreResult = BackupManager.restoreBackup(context, Uri.fromFile(zipFile))
        assertTrue("Expected restore Success, got $restoreResult", restoreResult is BackupManager.Result.Success)

        val restoredQuestions = ContestManager.questions(context)
        assertEquals(1, restoredQuestions.size)
        val rq = restoredQuestions.single()
        assertEquals(q.id, rq.id)
        assertEquals("كم عدد أركان الإسلام؟", rq.questionText)
        assertEquals("5", rq.correctAnswer)
        assertEquals(ContestQuestionStatus.SETTLED, rq.status)
        assertEquals(1, rq.awardedCount)
        assertEquals("773333333", rq.entries.single().phone)
        assertEquals(ContestEntryStatus.WINNER_AWARDED, rq.entries.single().status)
    }
}
