package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackgroundClosedUiExecutionRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()

        listOf(
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SIM_ROUTING_CACHE,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_LICENSE,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_SMS_SENT_PARTS
        ).forEach { pref ->
            context.getSharedPreferences(pref, Context.MODE_PRIVATE).edit().clear().commit()
        }

        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        shadowOf(app).grantPermissions(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE
        )
    }

    private fun buildSubInfo(subId: Int, slotIndex: Int, displayName: String): SubscriptionInfo {
        return ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(subId)
            .setSimSlotIndex(slotIndex)
            .setDisplayName(displayName)
            .setCarrierName(displayName)
            .buildSubscriptionInfo()
    }

    private fun setupDualSimWithDefaultSim2() {
        val sim1Info = buildSubInfo(subId = 11, slotIndex = 0, displayName = "YemenMobile SIM1")
        val sim2Info = buildSubInfo(subId = 22, slotIndex = 1, displayName = "YOU SIM2")
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)
    }

    /**
     * Builds a real 3GPP SMS-DELIVER PDU (UCS-2) with an alphanumeric sender (e.g. "Jaib")
     * and UTF-16BE Arabic/ASCII message body so SmsMessage.createFromPdu decodes it natively.
     */
    private fun createGsmDeliverPdu(senderAlpha: String, body: String): ByteArray {
        val out = ByteArrayOutputStream()
        // SMSC length = 0 (use default)
        out.write(0x00)
        // First octet of SMS-DELIVER
        out.write(0x04)

        // Originating Address: alphanumeric (TON = 5 -> 0xD0)
        val packedSender = packGsm7Bit(senderAlpha)
        val senderSemiOctets = ((senderAlpha.length * 7) + 3) / 4
        out.write(senderSemiOctets)
        out.write(0xD0)
        out.write(packedSender)

        // PID = 0x00
        out.write(0x00)
        // DCS = 0x08 (UCS-2 / UTF-16BE)
        out.write(0x08)
        // SCTS (7 bytes BCD timestamp: 26/12/01 12:00:00 +03)
        out.write(byteArrayOf(0x62, 0x21, 0x10, 0x21, 0x00, 0x00, 0x21))

        val ucs2Bytes = body.toByteArray(Charsets.UTF_16BE)
        out.write(ucs2Bytes.size)
        out.write(ucs2Bytes)
        return out.toByteArray()
    }

    private fun packGsm7Bit(text: String): ByteArray {
        val result = ByteArrayOutputStream()
        var current = 0
        var bits = 0
        for (ch in text) {
            val septet = ch.code and 0x7F
            current = current or (septet shl bits)
            bits += 7
            while (bits >= 8) {
                result.write(current and 0xFF)
                current = current ushr 8
                bits -= 8
            }
        }
        if (bits > 0) {
            result.write(current and 0xFF)
        }
        return result.toByteArray()
    }

    private fun buildIncomingSmsIntent(sender: String, body: String, subId: Int, slotIndex: Int? = null): Intent {
        val pdu = createGsmDeliverPdu(sender, body)
        return Intent("android.provider.Telephony.SMS_RECEIVED").apply {
            putExtra("pdus", arrayOf<Any>(pdu))
            putExtra("format", "3gpp")
            putExtra("subscription", subId)
            if (slotIndex != null) {
                putExtra("slot", slotIndex)
            }
        }
    }

    @Test
    fun `closed UI cold-start SmsReceiver synchronously settles 200 loan and saves 400 credit from 600 transfer`() {
        setupDualSimWithDefaultSim2()
        // No MainActivity launched and no prior CardStore.initializeFiles(context) call!
        val phone = "772072056"
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 200)
        assertNotNull(loanId)
        assertTrue(LoanManager.attachCard(context, loanId!!, "2001234567"))
        LoanManager.finishRequest(context, loanId, true)
        assertEquals(200, LoanManager.active(context, phone)?.effectiveRemaining)

        // Incoming Jaib transfer SMS of 600.00 riyal arrives while UI is completely closed
        val smsIntent = buildIncomingSmsIntent(
            sender = "Jaib",
            body = "استلمت تحويل 600.00 ريال من $phone",
            subId = 11,
            slotIndex = 0
        )
        SmsReceiver().onReceive(context, smsIntent)

        // Everything must be settled synchronously BEFORE onReceive returns!
        assertNull("200-riyal loan must be fully paid even with UI closed", LoanManager.active(context, phone))
        assertTrue("Loan must appear as PAID in ledger", LoanManager.records(context).any { it.id == loanId && it.status == "PAID" })
        assertEquals("Remaining 400 riyal surplus must be saved as credit", 400, SubscriberCreditManager.balance(context, phone))
        assertTrue("No pending queue item should remain for saved credit surplus", PendingQueue.pending(context).isEmpty())
        assertTrue(
            "OperationLog must record the closed-UI settlement and saved credit",
            OperationLog.recent(context, 10).any { it.phone == phone && it.status == "SUCCESS" && it.error.contains("400") }
        )
    }

    @Test
    fun `closed UI MIUI empty activeSubscriptionInfoList still routes SIM 1 accurately and confirms sale`() {
        // Step 1: While UI was previously open, SIM 1 (subId=11) & SIM 2 (subId=22) were verified & cached.
        setupDualSimWithDefaultSim2()
        val activeSlots = SimRouting.activeSimSlots(context)
        assertEquals(11, activeSlots[SimRouting.SIM1]?.subscriptionId)
        assertEquals(22, activeSlots[SimRouting.SIM2]?.subscriptionId)

        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "1009988776", SimRouting.SIM1)

        // Step 2: App UI is closed -> MIUI/HyperOS hides activeSubscriptionInfoList in background!
        shadowOf(subMgr).setActiveSubscriptionInfoList(emptyList())

        // Verify SIM routing uses verified cache for SIM 1 (11) and NEVER falls back to default SIM 2 (22)
        val sim1SendRoute = SimRouting.resolveForSending(context, SimRouting.SIM1, 11)
        assertTrue("Cached verified SIM 1 route must succeed in background", sim1SendRoute.isValid)
        assertEquals(SimRouting.SIM1, sim1SendRoute.sim)
        assertEquals(11, sim1SendRoute.subscriptionId)

        // Even if a stale SIM 2 subId (22) was passed for a SIM 1 sale, it must correct back to SIM 1 (11)
        val correctedRoute = SimRouting.resolveForSending(context, SimRouting.SIM1, 22)
        assertTrue(correctedRoute.isValid)
        assertEquals(SimRouting.SIM1, correctedRoute.sim)
        assertEquals(11, correctedRoute.subscriptionId)

        // Step 3: Incoming Jaib SMS arrives on SIM 1 (subId=11, NO slot extra!) while UI is closed
        val smsIntent = buildIncomingSmsIntent(
            sender = "Jaib",
            body = "استلمت تحويل 100 ريال من 772072056",
            subId = 11,
            slotIndex = null
        )
        assertEquals(SimRouting.SIM1, SimRouting.simFromIntent(context, smsIntent))
        SmsReceiver().onReceive(context, smsIntent)

        // Card must be taken from SIM 1 stock and moved to PROCESSING awaiting SMS sent callback
        assertEquals(0, CardStore.count(context, 100, SimRouting.SIM1))
        val inFlight = PendingQueue.pending(context).firstOrNull { it.phone == "772072056" }
        assertNotNull("Sale must be processed immediately in background", inFlight)
        assertEquals("PROCESSING", inFlight!!.state)
        assertEquals(SimRouting.SIM1, inFlight.sim)
        assertEquals(11, inFlight.subscriptionId)

        // Step 4: Android delivers SmsSentReceiver callback while UI is still closed
        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = inFlight.id,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = true
        )

        assertTrue("Queue must be empty after background sent callback", PendingQueue.pending(context).isEmpty())
        assertTrue(
            "Sale must be recorded on SIM 1 after background confirmation",
            CardStore.sales(context, SimRouting.SIM1).any { it.phone == "772072056" && it.card == "1009988776" }
        )
    }

    @Test
    fun `AlKamelBackgroundService syncs with ServiceControl and enters foreground mode cleanly`() {
        // Activate offline device-bound Ed25519 license for this test device using ephemeral test keypair
        val testKeyPair = Ed25519LicenseTestHelper.generateEphemeralKeyPair()
        ye.alkamel.cardsender.licensing.OfflineLicenseManager.verificationPublicKeyOverride = testKeyPair.publicKeyBytes
        try {
            val deviceId = ye.alkamel.cardsender.licensing.OfflineLicenseManager.getDeviceId(context)
            val lifetimeCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, deviceId)
            assertTrue(
                ye.alkamel.cardsender.licensing.OfflineLicenseManager.activate(context, lifetimeCode)
                    is ye.alkamel.cardsender.licensing.LicenseActivationResult.Success
            )

            ServiceControl.setEnabled(context, true)
            assertTrue(AlKamelBackgroundService.shouldRun(context))
            val startedIntent = shadowOf(app).nextStartedService
            assertNotNull("Enabling service control must start AlKamelBackgroundService", startedIntent)
            assertEquals(AlKamelBackgroundService::class.java.name, startedIntent.component?.className)

            // Start service controller directly to verify foreground notification & START_STICKY
            val controller = Robolectric.buildService(AlKamelBackgroundService::class.java).create()
            val service = controller.get()
            val startMode = service.onStartCommand(Intent(context, AlKamelBackgroundService::class.java), 0, 1)
            assertEquals(android.app.Service.START_STICKY, startMode)
            assertTrue("Service must enter foreground mode with notification", shadowOf(service).isForegroundStopped.not())
            assertNotNull("Foreground notification must be created", shadowOf(service).lastForegroundNotification)

            // Disabling ServiceControl must stop AlKamelBackgroundService cleanly
            ServiceControl.setEnabled(context, false)
            assertFalse(AlKamelBackgroundService.shouldRun(context))
            val stoppedIntent = shadowOf(app).nextStoppedService
            assertNotNull("Disabling service control must stop AlKamelBackgroundService", stoppedIntent)
            assertEquals(AlKamelBackgroundService::class.java.name, stoppedIntent.component?.className)
        } finally {
            ye.alkamel.cardsender.licensing.OfflineLicenseManager.verificationPublicKeyOverride = null
        }
    }

    @Test
    fun `closed UI cold-start Auto-Wallet transfer dispenses card and confirms via WalletSmsSentReceiver`() {
        setupDualSimWithDefaultSim2()
        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "1007778889", SimRouting.SIM1)

        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
        val sample = "تم استلام مبلغ 100 ريال من احمد علي رصيدك 5000 ريال"
        val walletId = AutoWalletDb(context).use { db ->
            val id = db.insertWallet(
                name = "محفظة تجريبية",
                senderAddress = "WalletPay",
                sampleMessage = sample,
                enabled = true
            )
            db.insertSubscriber(id, "احمد علي", "772072056", sample)
            id
        }
        assertTrue(walletId > 0)

        val captured = mutableListOf<String>()
        WalletSmsSender.transport = object : WalletSmsTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                operationUid: String
            ): CardSendResult {
                captured.add(operationUid)
                assertEquals(11, subscriptionId)
                assertTrue(message.contains("1007778889"))
                return CardSendResult(true)
            }
        }
        try {
            // Incoming wallet SMS arrives while UI is completely closed
            val smsIntent = buildIncomingSmsIntent(
                sender = "WalletPay",
                body = "تم استلام مبلغ 100 ريال من احمد علي رصيدك 5100 ريال",
                subId = 11,
                slotIndex = 0
            )
            SmsReceiver().onReceive(context, smsIntent)

            assertEquals("Wallet transfer SMS must be dispatched immediately with UI closed", 1, captured.size)
            val opUid = captured.single()

            // Confirm via WalletSmsSentReceiver while UI is still closed
            WalletSmsSentReceiver().handleSentCallback(
                app = context,
                operationUid = opUid,
                partIndex = 0,
                partCount = 1,
                sendResultCode = Activity.RESULT_OK
            )

            assertEquals("Card must be removed from SIM 1 stock after confirmation", 0, CardStore.count(context, 100, SimRouting.SIM1))
            assertTrue(
                "Sale must be recorded on SIM 1",
                CardStore.sales(context, SimRouting.SIM1).any { it.phone == "772072056" && it.card == "1007778889" }
            )
            val op = AutoWalletDb(context).use { it.getOperationByUid(opUid) }
            assertNotNull(op)
            assertEquals(WalletOperationStatus.SUCCESS, op!!.status)
        } finally {
            WalletSmsSender.transport = DefaultWalletSmsTransport
        }
    }
}
