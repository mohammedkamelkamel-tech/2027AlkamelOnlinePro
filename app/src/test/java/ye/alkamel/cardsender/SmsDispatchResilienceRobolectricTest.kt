package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmsDispatchResilienceRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    private data class SentWalletSms(
        val phone: String,
        val message: String,
        val subscriptionId: Int,
        val operationUid: String
    )

    private class CapturingWalletTransport : WalletSmsTransport {
        val calls = mutableListOf<SentWalletSms>()
        override fun send(
            context: Context,
            phone: String,
            message: String,
            subscriptionId: Int,
            operationUid: String
        ): CardSendResult {
            calls.add(SentWalletSms(phone, message, subscriptionId, operationUid))
            return CardSendResult(true)
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        SmsDispatchEngine.resetTestOverrides()
        WalletSmsSender.transport = DefaultWalletSmsTransport

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        context.deleteDatabase("auto_wallets.db")

        listOf(
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SIM_ROUTING_CACHE,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_LICENSE,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_SMS_SENT_PARTS,
            StorageConstants.PREF_WALLET_SMS_PARTS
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

        setupDualSim()
        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
    }

    @After
    fun tearDown() {
        SmsDispatchEngine.resetTestOverrides()
        WalletSmsSender.transport = DefaultWalletSmsTransport
    }

    private fun buildSubInfo(subId: Int, slotIndex: Int, displayName: String): SubscriptionInfo {
        return ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(subId)
            .setSimSlotIndex(slotIndex)
            .setDisplayName(displayName)
            .setCarrierName(displayName)
            .buildSubscriptionInfo()
    }

    private fun setupDualSim() {
        val sim1Info = buildSubInfo(subId = 11, slotIndex = 0, displayName = "YemenMobile SIM1")
        val sim2Info = buildSubInfo(subId = 22, slotIndex = 1, displayName = "YOU SIM2")
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)
    }

    @Test
    fun `consecutive SIM 1 Jaib transfers execute serialized without card duplication and preserve allocatedCard`() {
        CardStore.addCards(context, 100, "100111\n100222\n100333", SimRouting.SIM1)

        assertTrue(PendingQueue.enqueue(context, "fp-seq-1", 100, "771111111", SimRouting.SIM1, 11))
        assertTrue(PendingQueue.enqueue(context, "fp-seq-2", 100, "772222222", SimRouting.SIM1, 11))
        assertTrue(PendingQueue.enqueue(context, "fp-seq-3", 100, "773333333", SimRouting.SIM1, 11))

        val dispensedCards = mutableListOf<String>()

        // Process transfer #1; queue strictly dispatches one SIM 1 item in-flight at a time
        CardQueueProcessor.processBlocking(context)
        repeat(3) { step ->
            val current = PendingQueue.pending(context).first { it.state == "PROCESSING" }
            assertTrue("Step $step must record allocatedCard", current.allocatedCard.isNotBlank())
            dispensedCards.add(current.allocatedCard)

            // Confirm SMS sent -> automatically drains the next queued SIM 1 transfer
            SmsSentReceiver().handleSentCallback(
                context = context,
                queueId = current.id,
                partIndex = 0,
                partCount = 1,
                sendResultCode = Activity.RESULT_OK,
                drainSynchronously = true,
                attempt = 0,
                allowAutoRetry = false
            )
        }

        assertEquals("Each of the 3 consecutive transfers must get a distinct card", 3, dispensedCards.toSet().size)
        assertTrue("Queue must be completely drained after all 3 SMS callbacks succeed", PendingQueue.pending(context).isEmpty())
        assertTrue("All 3 stock cards dispensed", CardStore.cards(context, 100, SimRouting.SIM1).isEmpty())
        assertEquals(3, OperationLog.recent(context, 20).count { it.status == "SUCCESS" })
    }

    @Test
    fun `concurrent callers targeting SIM 1 are strictly serialized by SmsDispatchEngine`() {
        val activeOnSim1 = AtomicInteger(0)
        val maxConcurrentOnSim1 = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(4)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(4)
        val successes = AtomicInteger(0)

        try {
            repeat(4) {
                pool.execute {
                    startGate.await(5, TimeUnit.SECONDS)
                    val res = SmsDispatchEngine.dispatchSerialized(context, SimRouting.SIM1, 11) { _, _ ->
                        val now = activeOnSim1.incrementAndGet()
                        maxConcurrentOnSim1.updateAndGet { prev -> maxOf(prev, now) }
                        Thread.sleep(25)
                        activeOnSim1.decrementAndGet()
                    }
                    if (res.success) successes.incrementAndGet()
                    doneGate.countDown()
                }
            }
            startGate.countDown()
            assertTrue(doneGate.await(5, TimeUnit.SECONDS))
            assertEquals("All 4 concurrent SIM 1 dispatches must succeed", 4, successes.get())
            assertEquals("At most 1 thread may hold SIM 1 SmsManager at any instant", 1, maxConcurrentOnSim1.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `SmsSentReceiver auto-retries transient failure reusing exact allocatedCard and exhausts cleanly into REVIEW`() {
        CardStore.addCards(context, 100, "200111\n200222", SimRouting.SIM1)
        // Use a long delay so the scheduled background timer does not race our deterministic verification
        SmsDispatchEngine.callbackRetryDelaysMs = listOf(60_000L, 60_000L)

        assertTrue(PendingQueue.enqueue(context, "fp-retry-1", 100, "774444444", SimRouting.SIM1, 11))
        val qId = PendingQueue.pending(context).first().id
        CardQueueProcessor.processBlocking(context)

        val initialSale = PendingQueue.findById(context, qId)!!
        assertEquals("200111", initialSale.allocatedCard)
        assertEquals("Stock must still hold second card 200222", listOf("200222"), CardStore.cards(context, 100, SimRouting.SIM1))

        // Attempt 0 fails with RESULT_ERROR_GENERIC_FAILURE -> schedules auto-retry #1
        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = qId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_GENERIC_FAILURE,
            drainSynchronously = false,
            attempt = 0,
            allowAutoRetry = true
        )

        val afterFail1 = PendingQueue.findById(context, qId)!!
        assertEquals("RETRYABLE", afterFail1.state)
        assertEquals(1, afterFail1.smsAttempt)
        assertEquals("200111", afterFail1.allocatedCard)
        assertTrue(afterFail1.error.contains("إعادة الإرسال تلقائياً"))

        // Execute retry #1 -> MUST reuse exact allocatedCard 200111 and NOT touch 200222
        CardQueueProcessor.processBlocking(context)
        val duringRetry1 = PendingQueue.findById(context, qId)!!
        assertEquals("PROCESSING", duringRetry1.state)
        assertEquals("200111", duringRetry1.allocatedCard)
        assertEquals("Retry must NEVER draw a second card from stock", listOf("200222"), CardStore.cards(context, 100, SimRouting.SIM1))

        // Exhaust retries (final attempt = MAX_AUTO_RETRIES fails with NO_SERVICE)
        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = qId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_NO_SERVICE,
            drainSynchronously = false,
            attempt = SmsDispatchEngine.MAX_AUTO_RETRIES,
            allowAutoRetry = true
        )

        val exhausted = PendingQueue.findById(context, qId)!!
        assertEquals("REVIEW", exhausted.state)
        assertEquals("200111", exhausted.allocatedCard)
        assertTrue("Failure reason must clearly describe NO_SERVICE", exhausted.error.contains("لا توجد خدمة"))
        assertEquals("Stock must STILL have 200222 untouched", listOf("200222"), CardStore.cards(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `manual instant resend of queued item and logged failed operation reuses exact dispensed card`() {
        CardStore.addCards(context, 100, "300111\n300222", SimRouting.SIM1)

        // Part A: Queued REVIEW item with allocatedCard
        assertTrue(PendingQueue.enqueue(context, "fp-manual-q", 100, "775555555", SimRouting.SIM1, 11))
        val qId = PendingQueue.pending(context).first().id
        CardQueueProcessor.processBlocking(context)
        val op = OperationLog.recent(context, 10).first { it.queueId == qId }

        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = qId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_NO_SERVICE,
            drainSynchronously = false,
            attempt = SmsDispatchEngine.MAX_AUTO_RETRIES,
            allowAutoRetry = true
        )
        assertEquals("REVIEW", PendingQueue.findById(context, qId)!!.state)

        // Manual resend from app UI
        assertTrue(PendingQueue.retryAfterReview(context, qId))
        CardQueueProcessor.processBlocking(context)

        val resentSale = PendingQueue.findById(context, qId)!!
        assertEquals("PROCESSING", resentSale.state)
        assertEquals("300111", resentSale.allocatedCard)
        assertEquals("Manual resend must NOT draw card 300222", listOf("300222"), CardStore.cards(context, 100, SimRouting.SIM1))

        // Confirm delivery
        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = qId,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = false,
            attempt = 0,
            allowAutoRetry = false
        )
        assertTrue(PendingQueue.pending(context).isEmpty())
        assertEquals("SUCCESS", OperationLog.findById(context, op.id)!!.status)

        // Part B: Direct instant resend of a logged FAILED operation (no longer in PendingQueue)
        val failedOpId = OperationLog.start(context, 100, "776666666", "300999", "", SimRouting.SIM1)
        OperationLog.finish(context, failedOpId, false, "فشل مؤقت")
        val failedOp = OperationLog.findById(context, failedOpId)!!

        val latch = CountDownLatch(1)
        var sendResult: CardSendResult? = null
        CardQueueProcessor.resendLoggedOperationNow(context, failedOp) { res ->
            sendResult = res
            latch.countDown()
        }
        assertTrue("Direct resend must finish promptly", latch.await(5, TimeUnit.SECONDS))
        assertTrue("Direct resend should submit SMS cleanly", sendResult?.success == true)
        assertEquals("Stock must remain untouched during logged card resend", listOf("300222"), CardStore.cards(context, 100, SimRouting.SIM1))

        // Direct resend callback marks SUCCESS
        SmsSentReceiver().handleDirectResendCallback(
            context = context,
            operationId = failedOpId,
            phone = "776666666",
            card = "300999",
            amount = 100,
            sim = SimRouting.SIM1,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK
        )
        assertEquals("SUCCESS", OperationLog.findById(context, failedOpId)!!.status)
    }

    @Test
    fun `WalletSmsSentReceiver auto-retry and WalletTransferEngine resendOperation reuse allocated card`() {
        val transport = CapturingWalletTransport()
        WalletSmsSender.transport = transport
        SmsDispatchEngine.callbackRetryDelaysMs = listOf(60_000L, 60_000L)

        CardStore.addCards(context, 100, "400111\n400222", SimRouting.SIM1)
        val template = "استلمت 100.00\nمن علي سالم\nرصيدك 500.00 ر.ي"
        AutoWalletDb(context).use { db ->
            val walletId = db.insertWallet("جيب", "Jaib", template, true)
            db.insertSubscriber(walletId, "علي سالم", "777888999", template)
        }

        val handled = WalletTransferEngine.handleIncomingSms(
            context = context,
            originating = "Jaib",
            displayOriginating = "Jaib",
            rawBody = "استلمت 100.00\nمن علي سالم\nرصيدك 600.00 ر.ي",
            smsTimestamp = 1_700_000_000_000L,
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        assertTrue(handled)
        assertEquals(1, transport.calls.size)

        val opUid = transport.calls.first().operationUid
        val initialOp = AutoWalletDb(context).use { it.getOperationByUid(opUid)!! }
        assertEquals(WalletOperationStatus.PENDING, initialOp.status)
        assertEquals("400111", initialOp.cardNumber)

        // Transient carrier error with auto-retry enabled -> stays PENDING with retry note
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = opUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_GENERIC_FAILURE,
            attempt = 0,
            allowAutoRetry = true
        )
        val retryingOp = AutoWalletDb(context).use { it.getOperationByUid(opUid)!! }
        assertEquals(WalletOperationStatus.PENDING, retryingOp.status)
        assertTrue(retryingOp.failureReason.contains("إعادة الإرسال تلقائياً"))

        // Drive scheduled retry #1 -> must send exact card 400111
        WalletTransferEngine.retryPendingOperation(context, opUid, 1)
        assertEquals(2, transport.calls.size)
        assertTrue(transport.calls[1].message.contains("400111"))

        // Exhaust retries -> transitions to FAILED while preserving 400111
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = opUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_NO_SERVICE,
            attempt = SmsDispatchEngine.MAX_AUTO_RETRIES,
            allowAutoRetry = true
        )
        val failedOp = AutoWalletDb(context).use { it.getOperationByUid(opUid)!! }
        assertEquals(WalletOperationStatus.FAILED, failedOp.status)
        assertEquals("400111", failedOp.cardNumber)
        assertTrue(failedOp.failureReason.contains("لا توجد خدمة"))

        // Manual instant resend from UI -> reuses exact card 400111 (does NOT touch 400222)
        val resendRes = WalletTransferEngine.resendOperation(context, opUid)
        assertTrue(resendRes.success)
        assertEquals(3, transport.calls.size)
        assertTrue(transport.calls[2].message.contains("400111"))

        // Carrier confirms RESULT_OK -> SUCCESS and 400111 removed from stock while 400222 remains
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = opUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            attempt = 0,
            allowAutoRetry = true
        )
        val finalOp = AutoWalletDb(context).use { it.getOperationByUid(opUid)!! }
        assertEquals(WalletOperationStatus.SUCCESS, finalOp.status)
        assertEquals(listOf("400222"), CardStore.cards(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `SmsDispatchEngine dispatchSerialized retries transient SmsManager exception and succeeds`() {
        val attempts = AtomicInteger(0)
        val result = SmsDispatchEngine.dispatchSerialized(
            context = context,
            requestedSim = SimRouting.SIM1,
            providedSubscriptionId = 11
        ) { route, _ ->
            assertEquals(SimRouting.SIM1, route.sim)
            assertEquals(11, route.subscriptionId)
            if (attempts.incrementAndGet() < 3) {
                throw IllegalStateException("SIM 1 modem busy")
            }
        }
        assertTrue("Should succeed on 3rd attempt after 2 transient exceptions", result.success)
        assertEquals(3, attempts.get())
    }
}
