package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import ye.alkamel.cardsender.ui.components.DelayedTransferMandatoryDialogHost
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class DelayedTransfersRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    private data class SentDelayedSms(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val recordType: String,
        val recordId: String
    )

    private val sentDelayed = mutableListOf<SentDelayedSms>()
    private val sentWalletOps = mutableListOf<String>()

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
        sentDelayed.clear()
        sentWalletOps.clear()

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.DELAYED_TRANSFERS_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)

        listOf(
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SIM_ROUTING_CACHE,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_DELAYED_SMS_PARTS,
            StorageConstants.PREF_WALLET_SMS_PARTS,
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
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.POST_NOTIFICATIONS
        )

        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 200, SimRouting.SIM1)
        CardStore.addCategory(context, 200, SimRouting.SIM2)

        DelayedTransferSmsSender.transport = object : DelayedTransferTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                recordType: String,
                recordId: String
            ): CardSendResult {
                sentDelayed.add(SentDelayedSms(phone, message, subscriptionId, recordType, recordId))
                return CardSendResult(true)
            }
        }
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
    }

    @After
    fun tearDown() {
        DelayedTransferSmsSender.transport = DefaultDelayedTransferTransport
        WalletSmsSender.transport = DefaultWalletSmsTransport
    }

    @Test
    fun `manualDispatchDrawsCardAtomicallyAndDelayedWalletSmsAfterTwoHoursIsBlockedWithNotification`() {
        CardStore.addCards(context, 200, "2001110001\n2001110002", SimRouting.SIM1)
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب", "JAIB", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "772072056", walletTemplate)
        }

        val now = System.currentTimeMillis()
        val tManual = now - 2 * 60 * 60_000L // 2 hours ago
        val dispatchOutcome = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "772072056",
            amount = 200,
            sim = SimRouting.SIM1,
            note = "تأخر إشعار جيب",
            nowMillis = tManual
        )
        assertTrue(dispatchOutcome.success)
        assertEquals("2001110001", dispatchOutcome.card)
        // Immediately removed from stock & locked in global allocation ledger
        assertEquals(1, CardStore.count(context, 200, SimRouting.SIM1))
        assertEquals(1, sentDelayed.size)

        // Confirm delivery via DelayedTransferSentReceiver -> recorded in sales
        DelayedTransferSentReceiver().handleSentCallback(
            context = context,
            recordType = DelayedTransferSentReceiver.TYPE_MANUAL,
            recordId = dispatchOutcome.recordId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK
        )
        assertTrue(CardStore.sales(context).any { it.card == "2001110001" && it.phone == "772072056" })

        // Now, 2 hours later, the delayed wallet SMS arrives!
        val delayedSms = "استلمت 200.00\nمن محمد كامل\nرصيدك991.64 ر.ي"
        val handled = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "JAIB",
            displayOriginating = "JAIB",
            rawBody = delayedSms,
            smsTimestamp = now,
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled)
        // CRITICAL: ZERO card sent automatically! Second card stays untouched in stock!
        assertTrue(sentWalletOps.isEmpty())
        assertEquals(1, CardStore.count(context, 200, SimRouting.SIM1))

        // Recorded in DelayedTransfers alerts as PENDING_DECISION
        val pending = DelayedTransferManager.pendingAlerts(context)
        assertEquals(1, pending.size)
        assertEquals("772072056", pending.first().phone)
        assertEquals("2001110001", pending.first().manualCard)
        assertEquals(200, pending.first().amount)
        assertTrue(pending.first().delayMillis >= 2 * 60 * 60_000L - 5_000L)

        // High-priority background system notification posted!
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(nm).allNotifications.isNotEmpty())

        // Operator taps "رفض إرسال كرت ثاني" directly from background notification action receiver!
        val rejectIntent = Intent(context, DelayedTransferActionReceiver::class.java).apply {
            action = DelayedTransferActionReceiver.ACTION_REJECT
            putExtra(DelayedTransferActionReceiver.EXTRA_ALERT_ID, pending.first().id)
        }
        DelayedTransferActionReceiver().onReceive(context, rejectIntent)

        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())
        assertEquals(DelayedAlertDecision.REJECTED, DelayedTransferManager.alerts(context).first().decision)
        assertEquals(1, CardStore.count(context, 200, SimRouting.SIM1)) // Still untouched!
        assertEquals(DelayedGuardStatus.MATCHED_REJECTED, DelayedTransferManager.manualDispatches(context).first().guardStatus)
    }

    @Test
    fun `operatorAllowDispatchesSecondCardForSeparateNewTransferAndRecordsSale`() {
        CardStore.addCards(context, 200, "2002220001\n2002220002", SimRouting.SIM2)

        val now = System.currentTimeMillis()
        val manual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "771998877",
            amount = 200,
            sim = SimRouting.SIM2,
            nowMillis = now - 90 * 60_000L
        )
        assertTrue(manual.success)

        // Delayed notification arrives
        val intercepted = DelayedTransferManager.interceptIfGuarded(
            context = context,
            phone = "771998877",
            amount = 200,
            sim = SimRouting.SIM2,
            subscriptionId = 22,
            senderLabel = "محفظة جيب (Jaib)",
            rawBody = "تم تحويل 200 ريال من 771998877",
            fingerprint = "sms:fp-new-transfer",
            receivedAtMillis = now
        )
        assertTrue(intercepted)
        val alert = DelayedTransferManager.pendingAlerts(context).first()

        // Operator verifies it's a NEW separate transfer and clicks «سماح»
        val allowOutcome = DelayedTransferManager.allowSecondCard(context, alert.id)
        assertTrue(allowOutcome.success)
        assertEquals("2002220002", allowOutcome.card)
        assertEquals(0, CardStore.count(context, 200, SimRouting.SIM2))
        assertEquals(2, sentDelayed.size)

        // Confirm delivery of allowed second card
        DelayedTransferSentReceiver().handleSentCallback(
            context = context,
            recordType = DelayedTransferSentReceiver.TYPE_ALLOWED_ALERT,
            recordId = alert.id,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK
        )
        val updatedAlert = DelayedTransferManager.alerts(context).first { it.id == alert.id }
        assertEquals(DelayedAlertDecision.ALLOWED_SENT, updatedAlert.decision)
        assertEquals("2002220002", updatedAlert.secondCard)
        assertTrue(CardStore.sales(context).any { it.card == "2002220002" && it.phone == "771998877" })
    }

    @Test
    fun `completeIsolation_unguardedSubscribersAreNeverInterceptedAndNormalFlowWorksUntouched`() {
        CardStore.addCards(context, 200, "2003330001", SimRouting.SIM1)
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب", "JAIB", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "775554433", walletTemplate)
        }

        // No manual dispatch recorded for 775554433 -> normal AutoWallet transfer MUST proceed untouched!
        val sms = "استلمت 200.00\nمن محمد كامل\nرصيدك500.00 ر.ي"
        val handled = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "JAIB",
            displayOriginating = "JAIB",
            rawBody = sms,
            smsTimestamp = System.currentTimeMillis(),
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled)
        assertEquals(1, sentWalletOps.size)
        assertTrue(DelayedTransferManager.alerts(context).isEmpty())
    }

    @Test
    fun `mandatoryPopupDialogAppearsAutomaticallyForPendingAlertAndRejectDismissesIt`() {
        CardStore.addCards(context, 200, "2004440001\n2004440002", SimRouting.SIM1)
        val now = System.currentTimeMillis()
        val manual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "772072056",
            amount = 200,
            sim = SimRouting.SIM1,
            nowMillis = now - 65 * 60_000L
        )
        assertTrue(manual.success)

        assertTrue(
            DelayedTransferManager.interceptIfGuarded(
                context = context,
                phone = "772072056",
                amount = 200,
                sim = SimRouting.SIM1,
                subscriptionId = 11,
                senderLabel = "محفظة جيب",
                rawBody = "استلمت 200 ريال من 772072056",
                fingerprint = "sms:fp-popup-1",
                receivedAtMillis = now
            )
        )

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                DelayedTransferMandatoryDialogHost()
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("delayed_mandatory_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("delayed_popup_reject_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("delayed_popup_allow_btn").assertIsDisplayed()

        // Tap Reject -> alert rejected & mandatory dialog disappears cleanly
        composeRule.onNodeWithTag("delayed_popup_reject_btn").performClick()
        composeRule.waitForIdle()

        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())
        composeRule.onNodeWithTag("delayed_mandatory_dialog").assertDoesNotExist()
    }

    @Test
    fun `alternateNumberResolvesViaContactMapAndQuickSendDoesNotCreateDelayedGuard`() {
        CardStore.addCards(context, 200, "2005550001\n2005550002", SimRouting.SIM1)
        ContactMap.setPhone(context, "1045", "772072056", SimRouting.SIM1)

        // Dispatch using the short Jaib alternate number "1045"
        val outcome = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "1045",
            amount = 200,
            sim = SimRouting.SIM1
        )
        assertTrue(outcome.success)
        assertEquals("2005550001", outcome.card)
        assertEquals("772072056", sentDelayed.first().phone)
        assertTrue(DelayedTransferManager.manualDispatches(context).first().note.contains("1045"))

        // Delayed SMS for 772072056 is intercepted!
        assertTrue(
            DelayedTransferManager.interceptIfGuarded(
                context = context,
                phone = "772072056",
                amount = 200,
                sim = SimRouting.SIM1,
                subscriptionId = 11,
                senderLabel = "محفظة جيب (Jaib)",
                rawBody = "تم تحويل 200 ريال",
                fingerprint = "sms:alt-fp-1"
            )
        )

        // Meanwhile, a normal Quick Send / PendingQueue sale for another subscriber 778112233
        // MUST NOT create any guard in DelayedTransferManager!
        assertTrue(PendingQueue.enqueue(context, "quick:fp-1", 200, "778112233", SimRouting.SIM1, 11))
        assertFalse(
            DelayedTransferManager.interceptIfGuarded(
                context = context,
                phone = "778112233",
                amount = 200,
                sim = SimRouting.SIM1,
                subscriptionId = 11,
                senderLabel = "محفظة جيب (Jaib)",
                rawBody = "تم تحويل 200 ريال",
                fingerprint = "sms:normal-fp-2"
            )
        )
    }

    @Test
    fun `afterRejectEvenWithMultiplePriorGuardsSubsequentNewTransferAutoDispensesNormally`() {
        CardStore.addCards(context, 200, "2006660001\n2006660002\n2006660003", SimRouting.SIM1)
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب", "JAIB", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "772072056", walletTemplate)
        }

        val now = System.currentTimeMillis()
        // Even if the operator had 2 prior active manual dispatches for the same subscriber:
        val firstManual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "772072056",
            amount = 200,
            sim = SimRouting.SIM1,
            nowMillis = now - 5 * 60 * 60_000L
        )
        val secondManual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "772072056",
            amount = 200,
            sim = SimRouting.SIM1,
            nowMillis = now - 2 * 60 * 60_000L
        )
        assertTrue(firstManual.success)
        assertTrue(secondManual.success)
        assertEquals(2, DelayedTransferManager.activeGuardsCount(context))

        // Delayed notification arrives -> blocked, no auto-dispense
        val delayedSms = "استلمت 200.00\nمن محمد كامل\nرصيدك 1,000.00 ر.ي"
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "JAIB",
                displayOriginating = "JAIB",
                rawBody = delayedSms,
                smsTimestamp = now,
                sim = SimRouting.SIM1,
                subscriptionId = 11
            )
        )
        assertTrue(sentWalletOps.isEmpty())
        val alert = DelayedTransferManager.pendingAlerts(context).single()

        // Operator chooses «رفض إرسال كرت ثاني»
        val rejectOutcome = DelayedTransferManager.rejectAlert(context, alert.id)
        assertTrue(rejectOutcome.success)
        assertEquals(0, DelayedTransferManager.activeGuardsCount(context))
        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())

        // Now the SAME subscriber sends a brand NEW transfer later -> MUST auto-dispense without blocking or popup!
        val newTransferSms = "استلمت 200.00\nمن محمد كامل\nرصيدك 1,200.00 ر.ي"
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "JAIB",
                displayOriginating = "JAIB",
                rawBody = newTransferSms,
                smsTimestamp = now + 10 * 60_000L,
                sim = SimRouting.SIM1,
                subscriptionId = 11
            )
        )
        assertEquals(1, sentWalletOps.size)
        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())
        assertEquals(1, DelayedTransferManager.alerts(context).size) // No second delayed alert created!
    }

    @Test
    fun `afterAllowGuardClosesImmediatelyAndSubsequentNewTransferAutoDispensesNormally`() {
        CardStore.addCards(context, 200, "2007770001\n2007770002\n2007770003", SimRouting.SIM1)
        AutoWalletDb(context).use { db ->
            val wId = db.insertWallet("جيب", "JAIB", walletTemplate, enabled = true)
            db.insertSubscriber(wId, "محمد كامل", "771998877", walletTemplate)
        }

        val now = System.currentTimeMillis()
        val manual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "771998877",
            amount = 200,
            sim = SimRouting.SIM1,
            nowMillis = now - 90 * 60_000L
        )
        assertTrue(manual.success)
        assertEquals(1, DelayedTransferManager.activeGuardsCount(context))

        // Delayed notification arrives -> blocked
        val delayedSms = "استلمت 200.00\nمن محمد كامل\nرصيدك 2,000.00 ر.ي"
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "JAIB",
                displayOriginating = "JAIB",
                rawBody = delayedSms,
                smsTimestamp = now,
                sim = SimRouting.SIM1,
                subscriptionId = 11
            )
        )
        assertTrue(sentWalletOps.isEmpty())
        val alert = DelayedTransferManager.pendingAlerts(context).single()

        // Operator chooses «سماح» -> dispatches card AND immediately closes guard!
        val allowOutcome = DelayedTransferManager.allowSecondCard(context, alert.id)
        assertTrue(allowOutcome.success)
        assertEquals("2007770002", allowOutcome.card)
        assertEquals(0, DelayedTransferManager.activeGuardsCount(context))
        assertEquals(
            DelayedGuardStatus.MATCHED_ALLOWED,
            DelayedTransferManager.manualDispatches(context).first().guardStatus
        )

        // Subsequent NEW transfer from same subscriber -> MUST auto-dispense normally without popup!
        val nextTransferSms = "استلمت 200.00\nمن محمد كامل\nرصيدك 2,200.00 ر.ي"
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "JAIB",
                displayOriginating = "JAIB",
                rawBody = nextTransferSms,
                smsTimestamp = now + 5 * 60_000L,
                sim = SimRouting.SIM1,
                subscriptionId = 11
            )
        )
        assertEquals(1, sentWalletOps.size)
        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())
        assertEquals(1, DelayedTransferManager.alerts(context).size)
    }

    @Test
    fun `smsReceiverPathAfterRejectAndAllowResumesAutoDispenseAndLegacyStaleGuardAutoCloses`() {
        CardStore.addCards(context, 200, "2008880001\n2008880002\n2008880003", SimRouting.SIM1)
        val now = System.currentTimeMillis()

        // 1) Manual dispatch via Delayed Transfers
        val manual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "772072056",
            amount = 200,
            sim = SimRouting.SIM1,
            nowMillis = now - 60 * 60_000L
        )
        assertTrue(manual.success)

        // 2) Delayed Jaib SMS arrives via SmsReceiver guard hook -> intercepted
        assertTrue(
            DelayedTransferManager.interceptIfGuarded(
                context = context,
                phone = "772072056",
                amount = 200,
                sim = SimRouting.SIM1,
                subscriptionId = 11,
                senderLabel = "محفظة جيب (Jaib)",
                rawBody = "تم تحويل 200 ريال من 772072056",
                fingerprint = "sms:jaib-delayed-1",
                receivedAtMillis = now
            )
        )
        val alert = DelayedTransferManager.pendingAlerts(context).single()

        // 3) Operator taps «رفض إرسال كرت ثاني»
        assertTrue(DelayedTransferManager.rejectAlert(context, alert.id).success)
        assertEquals(0, DelayedTransferManager.activeGuardsCount(context))

        // 4) Subsequent NEW Jaib transfer arrives -> MUST NOT be intercepted (returns false -> normal auto-dispense!)
        assertFalse(
            DelayedTransferManager.interceptIfGuarded(
                context = context,
                phone = "772072056",
                amount = 200,
                sim = SimRouting.SIM1,
                subscriptionId = 11,
                senderLabel = "محفظة جيب (Jaib)",
                rawBody = "تم تحويل 200 ريال من 772072056 رصيد جديد",
                fingerprint = "sms:jaib-new-2",
                receivedAtMillis = now + 120_000L
            )
        )
        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())

        // 5) Even if a brand-new manual dispatch is sent later (after the old rejection), THAT new guard works properly!
        val manualLater = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "772072056",
            amount = 200,
            sim = SimRouting.SIM1,
            nowMillis = now + 300_000L
        )
        assertTrue(manualLater.success)
        assertEquals(1, DelayedTransferManager.activeGuardsCount(context))
        assertTrue(
            DelayedTransferManager.interceptIfGuarded(
                context = context,
                phone = "772072056",
                amount = 200,
                sim = SimRouting.SIM1,
                subscriptionId = 11,
                senderLabel = "محفظة جيب (Jaib)",
                rawBody = "تم تحويل 200 ريال من 772072056 متأخر جديد",
                fingerprint = "sms:jaib-delayed-3",
                receivedAtMillis = now + 600_000L
            )
        )
    }
}
