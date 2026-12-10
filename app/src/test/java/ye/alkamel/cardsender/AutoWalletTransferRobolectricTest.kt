package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.Uri
import android.telephony.SmsManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.navigation.AlKamelNavHost
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class AutoWalletTransferRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    private data class CapturedSms(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val operationUid: String
    )

    private class FakeWalletTransport(
        var failImmediately: Boolean = false,
        var failMessage: String = "فشل مؤقت في الاتصال بالشبكة"
    ) : WalletSmsTransport {
        val sent = mutableListOf<CapturedSms>()
        override fun send(
            context: Context,
            phone: String,
            message: String,
            subscriptionId: Int,
            operationUid: String
        ): CardSendResult {
            if (failImmediately) return CardSendResult(false, failMessage)
            sent.add(CapturedSms(phone, message, subscriptionId, operationUid))
            return CardSendResult(true)
        }
    }

    private lateinit var fakeTransport: FakeWalletTransport

    private val sampleTemplate = """
        استلمت 100.00
        من محمد كامل
        رصيدك1,191.64 ر.ي
    """.trimIndent()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val app = context as Application
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS
        )
        CardStore.initializeFiles(context)
        fakeTransport = FakeWalletTransport()
        WalletSmsSender.transport = fakeTransport
    }

    @After
    fun tearDown() {
        WalletSmsSender.transport = DefaultWalletSmsTransport
    }

    @Test
    fun `parser learns user template structure and extracts variable amounts names and balances accurately`() {
        val analysis = WalletMessageParser.analyzeTemplate(sampleTemplate)
        assertTrue(analysis.isValid)
        assertEquals(100.0, analysis.sampleAmount!!, 0.001)
        assertEquals("محمد كامل", analysis.sampleSenderName)
        assertEquals("1,191.64", analysis.sampleRemainingBalance)

        // Incoming SMS with different amount and balance (exact user example)
        val incoming200 = """
            استلمت 200.00
            من محمد كامل
            رصيدك991.64 ر.ي
        """.trimIndent()
        val parsed = WalletMessageParser.parseIncoming(sampleTemplate, incoming200)
        assertNotNull(parsed)
        assertEquals(200.0, parsed!!.amount, 0.001)
        assertEquals(200, parsed.cardCategory)
        assertEquals("محمد كامل", parsed.senderName)
        assertEquals("991.64", parsed.remainingBalance)

        // Arabic-Indic numerals & extra spaces
        val arabicDigitsSms = """
            استلمت ٥٠٠.٠٠
            من أحمد علي ناصر
            رصيدك ٢,٥٠٠.٠٠ ر.ي
        """.trimIndent()
        val parsedAr = WalletMessageParser.parseIncoming(sampleTemplate, arabicDigitsSms)
        assertNotNull(parsedAr)
        assertEquals(500, parsedAr!!.cardCategory)
        assertEquals("أحمد علي ناصر", parsedAr.senderName)
        assertEquals("2,500.00", parsedAr.remainingBalance)

        // Optional remaining balance omitted in incoming SMS
        val noBalanceSms = """
            استلمت 250.00
            من محمد كامل
        """.trimIndent()
        val parsedNoBal = WalletMessageParser.parseIncoming(sampleTemplate, noBalanceSms)
        assertNotNull(parsedNoBal)
        assertEquals(250, parsedNoBal!!.cardCategory)
        assertNull(parsedNoBal.remainingBalance)

        // Non-matching OTP / debit / promotional messages MUST be rejected
        assertNull(WalletMessageParser.parseIncoming(sampleTemplate, "رمز التحقق الخاص بك هو 448811"))
        assertNull(WalletMessageParser.parseIncoming(sampleTemplate, "تم خصم 100.00 من حسابك رصيدك 500 ر.ي"))
        assertNull(WalletMessageParser.parseIncoming(sampleTemplate, "عرض خاص اشحن 100 ريال الآن"))
    }

    @Test
    fun `subscriber extraction reads name automatically from pasted transfer SMS`() {
        val pasted = """
            استلمت 100.00
            من محمد كامل
            رصيدك1,191.64 ر.ي
        """.trimIndent()
        val extracted = WalletMessageParser.extractSubscriberFromMessage(sampleTemplate, pasted)
        assertNotNull(extracted)
        assertEquals("محمد كامل", extracted!!.senderName)
        assertEquals(WalletMessageParser.normalizeArabicName("محمد كامل"), extracted.normalizedName)
    }

    @Test
    fun `end to end auto transfer sends exact card and deletes from CardStore only after SMS confirmation`() {
        CardStore.addCards(context, 200, "200111222\n200333444", SimRouting.SIM1)
        CardStore.addCards(context, 100, "100999888", SimRouting.SIM1)

        val walletId = AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("محفظة الكريمي", "Kuraimi", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771234567", sampleTemplate)
            wId
        }

        val incoming = """
            استلمت 200.00
            من محمد كامل
            رصيدك991.64 ر.ي
        """.trimIndent()

        val handled = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "Kuraimi",
            displayOriginating = "Kuraimi",
            rawBody = incoming,
            smsTimestamp = 1_732_000_000_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 1
        )
        assertTrue(handled)
        assertEquals(1, fakeTransport.sent.size)
        val sms = fakeTransport.sent.first()
        assertEquals("771234567", sms.phone)
        assertTrue(sms.message.contains("200111222"))

        // CRITICAL: Card MUST STILL BE in CardStore BEFORE Android confirms SMS send!
        assertEquals(2, CardStore.count(context, 200, SimRouting.SIM1))
        assertTrue(CardStore.cards(context, 200, SimRouting.SIM1).contains("200111222"))

        // Operation is PENDING while waiting for confirmation
        val pendingOp = AutoWalletDb(context).use { it.getOperationByUid(sms.operationUid) }
        assertNotNull(pendingOp)
        assertEquals(WalletOperationStatus.PENDING, pendingOp!!.status)

        // Confirm SMS delivery via WalletSmsSentReceiver (RESULT_OK)
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = sms.operationUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK
        )

        // NOW card MUST be deleted from CardStore, recorded in sales, and operation marked SUCCESS
        assertEquals(1, CardStore.count(context, 200, SimRouting.SIM1))
        assertFalse(CardStore.cards(context, 200, SimRouting.SIM1).contains("200111222"))
        assertTrue(CardStore.cards(context, 200, SimRouting.SIM1).contains("200333444"))
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1)) // 100-riyal stock untouched
        assertTrue(CardStore.sales(context).any { it.card == "200111222" && it.phone == "771234567" && it.amount == 200 })

        val finalOp = AutoWalletDb(context).use { it.getOperationByUid(sms.operationUid) }!!
        assertEquals(WalletOperationStatus.SUCCESS, finalOp.status)
        assertEquals(walletId, finalOp.walletId)
        assertEquals("محفظة الكريمي", finalOp.walletName)
        assertEquals("محمد كامل", finalOp.subscriberName)
        assertEquals("771234567", finalOp.subscriberPhone)
        assertEquals(200.0, finalOp.transferAmount, 0.001)
        assertEquals(200, finalOp.cardCategory)
        assertEquals("200111222", finalOp.cardNumber)
        assertEquals("", finalOp.failureReason)
    }

    @Test
    fun `sms send failure preserves card in CardStore inventory and logs failure reason`() {
        CardStore.addCards(context, 200, "200555666", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("فلوسك", "Floosak", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771111222", sampleTemplate)
        }

        val incoming = """
            استلمت 200.00
            من محمد كامل
            رصيدك991.64 ر.ي
        """.trimIndent()

        WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "Floosak",
            displayOriginating = "Floosak",
            rawBody = incoming,
            smsTimestamp = 1_732_000_001_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 1
        )
        assertEquals(1, fakeTransport.sent.size)
        val opUid = fakeTransport.sent.first().operationUid

        // Simulate carrier failure (NO_SERVICE)
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = opUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_NO_SERVICE
        )

        // Card MUST REMAIN in CardStore inventory and NOT be recorded as sold!
        assertEquals(1, CardStore.count(context, 200, SimRouting.SIM1))
        assertTrue(CardStore.cards(context, 200, SimRouting.SIM1).contains("200555666"))
        assertTrue(CardStore.sales(context).none { it.card == "200555666" })

        val failedOp = AutoWalletDb(context).use { it.getOperationByUid(opUid) }!!
        assertEquals(WalletOperationStatus.FAILED, failedOp.status)
        assertTrue(failedOp.failureReason.contains("لا توجد خدمة"))

        // Also test immediate SmsManager throw -> card still preserved
        fakeTransport.failImmediately = true
        val incoming2 = """
            استلمت 200.00
            من محمد كامل
            رصيدك791.64 ر.ي
        """.trimIndent()
        WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "Floosak",
            displayOriginating = "Floosak",
            rawBody = incoming2,
            smsTimestamp = 1_732_000_002_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 1
        )
        assertEquals(1, CardStore.count(context, 200, SimRouting.SIM1))
        val ops = AutoWalletDb(context).use { it.getOperations() }
        assertEquals(2, ops.size)
        assertEquals(WalletOperationStatus.FAILED, ops.first().status)
        assertTrue(ops.first().failureReason.contains("فشل مؤقت"))
    }

    @Test
    fun `duplicate transfer SMS is blocked persistently across repeated deliveries and db reopen`() {
        CardStore.addCards(context, 100, "10010101\n10020202", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("ون كاش", "OneCash", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "773334445", sampleTemplate)
        }

        val incoming = """
            استلمت 100.00
            من محمد كامل
            رصيدك1,191.64 ر.ي
        """.trimIndent()

        // First arrival
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "OneCash", "OneCash", incoming, 1_732_000_010_000L, SimRouting.SIM1, 1
            )
        )
        assertEquals(1, fakeTransport.sent.size)
        WalletSmsSentReceiver().handleSentCallback(context, fakeTransport.sent[0].operationUid, 0, 1, Activity.RESULT_OK)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))

        // Duplicate delivery with same timestamp AND delayed carrier retry with newer timestamp
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "OneCash", "OneCash", incoming, 1_732_000_010_000L, SimRouting.SIM1, 1
            )
        )
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "OneCash", "OneCash", incoming, 1_732_000_099_000L, SimRouting.SIM1, 1
            )
        )

        // Still only ONE SMS ever sent and second card remains untouched in stock!
        assertEquals(1, fakeTransport.sent.size)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
        assertEquals(1, AutoWalletDb(context).use { it.getOperations().size })
    }

    @Test
    fun `protection rules block unknown subscriber missing denomination disabled wallet unregistered sender and non matching SMS`() {
        // Stock only 100-riyal card (NO 200-riyal card!)
        CardStore.addCards(context, 100, "100777888", SimRouting.SIM1)

        val walletId = AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("كاش", "1212", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "775556667", sampleTemplate)
            wId
        }

        // 1. Unregistered sender -> returns false, no SMS, no operation logged
        assertFalse(
            WalletTransferEngine.handleIncomingSms(
                context, "UnknownSender", "UnknownSender", sampleTemplate, 1000L, SimRouting.SIM1, 1
            )
        )
        assertEquals(0, fakeTransport.sent.size)

        // 2. Non-matching SMS from registered sender -> ignored, no SMS, no operation logged
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "1212", "1212", "كود التفعيل السري 987654", 2000L, SimRouting.SIM1, 1
            )
        )
        assertEquals(0, fakeTransport.sent.size)
        assertEquals(0, AutoWalletDb(context).use { it.getOperations().size })

        // 3. Unknown subscriber -> no card sent, logged as FAILED
        val unknownSubSms = """
            استلمت 100.00
            من شخص غير مسجل
            رصيدك2,000.00 ر.ي
        """.trimIndent()
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "1212", "1212", unknownSubSms, 3000L, SimRouting.SIM1, 1
            )
        )
        assertEquals(0, fakeTransport.sent.size)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
        val opsAfterUnknown = AutoWalletDb(context).use { it.getOperations() }
        assertEquals(1, opsAfterUnknown.size)
        assertEquals(WalletOperationStatus.FAILED, opsAfterUnknown.first().status)
        assertTrue(opsAfterUnknown.first().failureReason.contains("غير مسجل"))

        // 4. Out-of-stock denomination (200 requested when only 100 exists) -> NEVER sends 100 card!
        val missingDenomSms = """
            استلمت 200.00
            من محمد كامل
            رصيدك1,800.00 ر.ي
        """.trimIndent()
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "1212", "1212", missingDenomSms, 4000L, SimRouting.SIM1, 1
            )
        )
        assertEquals(0, fakeTransport.sent.size)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
        val opsAfterNoCard = AutoWalletDb(context).use { it.getOperations() }
        assertEquals(2, opsAfterNoCard.size)
        assertEquals(WalletOperationStatus.NO_CARD_FOUND, opsAfterNoCard.first().status)

        // 5. Disabled wallet -> ignores even valid matching transfer SMS
        AutoWalletDb(context).use { it.setWalletEnabled(walletId, false) }
        val valid100Sms = """
            استلمت 100.00
            من محمد كامل
            رصيدك1,700.00 ر.ي
        """.trimIndent()
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context, "1212", "1212", valid100Sms, 5000L, SimRouting.SIM1, 1
            )
        )
        assertEquals(0, fakeTransport.sent.size)
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
        assertEquals(2, AutoWalletDb(context).use { it.getOperations().size })
    }

    @Test
    fun `backup and restore preserves AutoWallet database wallets subscribers and operations`() {
        CardStore.addCards(context, 100, "100444555", SimRouting.SIM1)
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("محفظة الكريمي", "Kuraimi", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771234567", sampleTemplate)
        }

        val backupZip = File(context.cacheDir, "test_auto_wallet_backup.zip")
        BackupManager.createBackupToFile(context, backupZip)

        // Wipe AutoWallet DB locally
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
        assertEquals(0, AutoWalletDb(context).use { it.getAllWallets().size })

        // Restore full backup
        val res = BackupManager.restoreBackup(context, Uri.fromFile(backupZip))
        assertTrue("Restore failed: $res", res is BackupManager.Result.Success)

        AutoWalletDb(context).use { db ->
            val wallets = db.getAllWallets()
            assertEquals(1, wallets.size)
            assertEquals("محفظة الكريمي", wallets.first().name)
            val subs = db.getSubscribers(wallets.first().id)
            assertEquals(1, subs.size)
            assertEquals("محمد كامل", subs.first().extractedName)
            assertEquals("771234567", subs.first().phone)
        }
        backupZip.delete()
    }

    @Test
    fun `ui flow navigates to AutoWallets adds wallet creates tab and adds subscriber with auto extracted name`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AlKamelNavHost()
            }
        }
        composeRule.waitForIdle()

        // Navigate via Services tab -> Auto Wallets card
        composeRule.onNodeWithTag("nav_tab_services").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("services_auto_wallets_card").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Open Add Wallet sheet
        composeRule.onNodeWithTag("auto_wallets_add_wallet_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("auto_wallet_name_input").performTextReplacement("محفظة الكريمي")
        composeRule.onNodeWithTag("auto_wallet_sender_input").performTextReplacement("Kuraimi")
        composeRule.onNodeWithTag("auto_wallet_sample_input").performTextReplacement(sampleTemplate)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("auto_wallet_save_btn")
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val saved = AutoWalletDb(context).use { it.getAllWallets().firstOrNull() } ?: return@waitUntil false
            composeRule.onAllNodes(hasTestTag("wallet_tab_${saved.id}")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Verify independent tab was created and wallet details are displayed
        val savedWallet = AutoWalletDb(context).use { it.getAllWallets().first() }
        composeRule.onNodeWithTag("wallet_tab_${savedWallet.id}").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("wallet_enable_switch"))
        composeRule.onNodeWithTag("wallet_enable_switch").assertIsDisplayed()

        // Open Add Subscriber sheet and paste full SMS (auto-extracts "محمد كامل")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("wallet_add_subscriber_btn"))
        composeRule.onNodeWithTag("wallet_add_subscriber_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subscriber_message_input").performTextReplacement(sampleTemplate)
        composeRule.onNodeWithTag("subscriber_phone_input").performTextReplacement("771234567")
        composeRule.waitForIdle()

        // Confirm automatic extracted name is displayed before saving
        composeRule.onNodeWithText("محمد كامل").assertIsDisplayed()
        composeRule.onNodeWithTag("subscriber_save_btn")
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val sub = AutoWalletDb(context).use { it.getSubscribers(savedWallet.id).firstOrNull() }
                ?: return@waitUntil false
            composeRule.onAllNodes(hasTestTag("subscriber_card_${sub.id}")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Verify persisted subscriber in DB
        val subs = AutoWalletDb(context).use { it.getSubscribers(savedWallet.id) }
        assertEquals(1, subs.size)
        assertEquals("محمد كامل", subs.first().extractedName)
        assertEquals("771234567", subs.first().phone)
    }

    @Test
    fun `two concurrent in-flight transfers never pick the same card and third transfer gets no card`() {
        CardStore.addCards(context, 200, "200111222\n200333444", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("الكريمي", "Kuraimi", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771111111", sampleTemplate)
            db.insertSubscriber(
                wId,
                "علي صالح",
                "772222222",
                "استلمت 100.00\nمن علي صالح\nرصيدك500.00 ر.ي"
            )
        }

        // Transfer #1 arrives and stays IN_FLIGHT (no callback yet)
        val sms1 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,000.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", sms1, 10_000L, SimRouting.SIM1, 1))

        // Transfer #2 arrives concurrently while #1 is still PENDING
        val sms2 = "استلمت 200.00\nمن علي صالح\nرصيدك1,200.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", sms2, 11_000L, SimRouting.SIM1, 1))

        assertEquals(2, fakeTransport.sent.size)
        assertTrue(fakeTransport.sent[0].message.contains("200111222"))
        assertTrue(fakeTransport.sent[1].message.contains("200333444"))
        // Both cards still physically in CardStore before confirmation
        assertEquals(2, CardStore.count(context, 200, SimRouting.SIM1))

        // Transfer #3 arrives when both cards are IN_FLIGHT -> must NOT reuse either card!
        val sms3 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,400.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", sms3, 12_000L, SimRouting.SIM1, 1))
        assertEquals(2, fakeTransport.sent.size)

        val ops = AutoWalletDb(context).use { it.getOperations() }
        assertEquals(3, ops.size)
        assertEquals(WalletOperationStatus.NO_CARD_FOUND, ops.first().status)

        // Confirm both in-flight sends -> both cards deleted & permanently consumed
        WalletSmsSentReceiver().handleSentCallback(context, fakeTransport.sent[0].operationUid, 0, 1, Activity.RESULT_OK)
        WalletSmsSentReceiver().handleSentCallback(context, fakeTransport.sent[1].operationUid, 0, 1, Activity.RESULT_OK)
        assertEquals(0, CardStore.count(context, 200, SimRouting.SIM1))
        // Neither confirmed card can ever be re-imported into CardStore
        assertEquals(0, CardStore.addCards(context, 200, "200111222\n200333444", SimRouting.SIM1))
    }

    @Test
    fun `cross-system lock prevents legacy CardStore takeFirstCard from grabbing in-flight AutoWallet card`() {
        CardStore.addCards(context, 200, "200111222\n200333444", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جوالي تلقائي", "AutoJawali", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771234567", sampleTemplate)
        }

        // AutoWallet starts sending card 200111222 (still IN_FLIGHT, still in CardStore file)
        val sms1 = "استلمت 200.00\nمن محمد كامل\nرصيدك900.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "AutoJawali", "AutoJawali", sms1, 20_000L, SimRouting.SIM1, 1))
        assertEquals(1, fakeTransport.sent.size)
        assertTrue(fakeTransport.sent[0].message.contains("200111222"))

        // Concurrent legacy flow (Jaib/Jawali/Salfni) calls CardStore.takeFirstCard()
        val legacyCard = CardStore.takeFirstCard(context, 200, SimRouting.SIM1)
        // MUST skip 200111222 and pick 200333444 instead!
        assertEquals("200333444", legacyCard)

        // And a second legacy takeFirstCard() must return null rather than stealing 200111222!
        assertNull(CardStore.takeFirstCard(context, 200, SimRouting.SIM1))

        // Confirm AutoWallet SMS -> 200111222 deleted and permanently blocked from re-import
        WalletSmsSentReceiver().handleSentCallback(context, fakeTransport.sent[0].operationUid, 0, 1, Activity.RESULT_OK)
        assertEquals(0, CardStore.count(context, 200, SimRouting.SIM1))
        assertTrue(CardStore.isCardAllocatedOrSold(context, "200111222"))
        assertEquals(0, CardStore.addCards(context, 200, "200111222", SimRouting.SIM1))
    }

    @Test
    fun `crash or reboot during pending send marks UNCONFIRMED keeps card blocks resend and handles late confirmation`() {
        CardStore.addCards(context, 200, "200111222\n200333444", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("الكريمي", "Kuraimi", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771234567", sampleTemplate)
        }

        val transfer1 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,500.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", transfer1, 30_000L, SimRouting.SIM1, 1))
        assertEquals(1, fakeTransport.sent.size)
        val op1Uid = fakeTransport.sent[0].operationUid
        assertTrue(fakeTransport.sent[0].message.contains("200111222"))

        // Simulate process crash / device reboot before SMS confirmation arrives
        val reconciled = WalletTransferEngine.reconcileInterruptedOperations(context, forceAll = true)
        assertEquals(1, reconciled)

        // Operation is now UNCONFIRMED, card 200111222 is STILL in CardStore (not deleted without RESULT_OK),
        // and its reservation is AMBIGUOUS_LOCKED.
        AutoWalletDb(context).use { db ->
            val op1 = db.getOperationByUid(op1Uid)!!
            assertEquals(WalletOperationStatus.UNCONFIRMED, op1.status)
            assertEquals(AutoWalletDb.RESERVATION_AMBIGUOUS_LOCKED, db.getCardReservationState("200111222"))
        }
        assertTrue(CardStore.cards(context, 200, SimRouting.SIM1).contains("200111222"))

        // Repeating transfer #1 after restart MUST NOT re-send!
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", transfer1, 35_000L, SimRouting.SIM1, 1))
        assertEquals(1, fakeTransport.sent.size)

        // A NEW transfer #2 MUST skip the ambiguously locked 200111222 and send 200333444!
        val transfer2 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,700.00 ر.ي"
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "Kuraimi", "Kuraimi", transfer2, 40_000L, SimRouting.SIM1, 1))
        assertEquals(2, fakeTransport.sent.size)
        assertTrue(fakeTransport.sent[1].message.contains("200333444"))

        // If a delayed Android RESULT_OK callback eventually arrives for op1, it still finalizes cleanly!
        WalletSmsSentReceiver().handleSentCallback(context, op1Uid, 0, 1, Activity.RESULT_OK)
        assertFalse(CardStore.cards(context, 200, SimRouting.SIM1).contains("200111222"))
        assertTrue(CardStore.sales(context).any { it.card == "200111222" })
        AutoWalletDb(context).use { db ->
            assertEquals(WalletOperationStatus.SUCCESS, db.getOperationByUid(op1Uid)!!.status)
            assertEquals(AutoWalletDb.RESERVATION_CONSUMED, db.getCardReservationState("200111222"))
        }
    }

    @Test
    fun `single-part failure releases lock for reuse while partial multipart failure locks ambiguous card`() {
        CardStore.addCards(context, 200, "200111222\n200333444", SimRouting.SIM1)

        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("فلوسك", "Floosak", sampleTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771234567", sampleTemplate)
        }

        // Case A: Single-part SMS fails cleanly (no part sent) -> card stays in stock AND lock is released
        val t1 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,000.00 ر.ي"
        WalletTransferEngine.handleIncomingSms(context, "Floosak", "Floosak", t1, 50_000L, SimRouting.SIM1, 1)
        val op1Uid = fakeTransport.sent[0].operationUid
        assertTrue(fakeTransport.sent[0].message.contains("200111222"))

        WalletSmsSentReceiver().handleSentCallback(context, op1Uid, 0, 1, SmsManager.RESULT_ERROR_NO_SERVICE)
        assertTrue(CardStore.cards(context, 200, SimRouting.SIM1).contains("200111222"))
        assertNull(AutoWalletDb(context).use { it.getCardReservationState("200111222") })

        // Next transfer cleanly picks 200111222 since it was never sent
        val t2 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,200.00 ر.ي"
        WalletTransferEngine.handleIncomingSms(context, "Floosak", "Floosak", t2, 51_000L, SimRouting.SIM1, 1)
        val op2Uid = fakeTransport.sent[1].operationUid
        assertTrue(fakeTransport.sent[1].message.contains("200111222"))

        // Case B: Multipart SMS has part 0 succeed, then part 1 fails!
        // Card must NOT be deleted from stock, AND must stay AMBIGUOUS_LOCKED so transfer #3 skips it.
        WalletSmsSentReceiver().handleSentCallback(context, op2Uid, 0, 2, Activity.RESULT_OK)
        WalletSmsSentReceiver().handleSentCallback(context, op2Uid, 1, 2, SmsManager.RESULT_ERROR_GENERIC_FAILURE)

        assertTrue(CardStore.cards(context, 200, SimRouting.SIM1).contains("200111222"))
        AutoWalletDb(context).use { db ->
            assertEquals(WalletOperationStatus.FAILED, db.getOperationByUid(op2Uid)!!.status)
            assertEquals(AutoWalletDb.RESERVATION_AMBIGUOUS_LOCKED, db.getCardReservationState("200111222"))
        }

        // Transfer #3 skips the partially-sent 200111222 and uses 200333444
        val t3 = "استلمت 200.00\nمن محمد كامل\nرصيدك1,400.00 ر.ي"
        WalletTransferEngine.handleIncomingSms(context, "Floosak", "Floosak", t3, 52_000L, SimRouting.SIM1, 1)
        assertEquals(3, fakeTransport.sent.size)
        assertTrue(fakeTransport.sent[2].message.contains("200333444"))
    }

    @Test
    fun `no-balance carrier retry within same minute is deduplicated persistently`() {
        CardStore.addCards(context, 100, "100111222\n100333444", SimRouting.SIM1)

        val noBalanceTemplate = "استلمت 100.00\nمن محمد كامل"
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("محفظة سريعة", "FastWallet", noBalanceTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771234567", noBalanceTemplate)
        }

        val incoming = "استلمت 100.00\nمن محمد كامل"
        val t0 = 1_732_000_020_000L // within minute bucket
        val tRetry = t0 + 15_000L   // carrier retry 15 seconds later in same 60s bucket

        assertTrue(WalletTransferEngine.handleIncomingSms(context, "FastWallet", "FastWallet", incoming, t0, SimRouting.SIM1, 1))
        assertTrue(WalletTransferEngine.handleIncomingSms(context, "FastWallet", "FastWallet", incoming, tRetry, SimRouting.SIM1, 1))

        assertEquals(1, fakeTransport.sent.size)
        assertEquals(1, AutoWalletDb(context).use { it.getOperations().size })
    }
}
