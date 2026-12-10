package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IncomingSmsRecoveryRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    data class FakeInboxRow(
        val id: Long,
        val address: String,
        val body: String,
        val date: Long,
        val dateSent: Long,
        val subId: Int
    )

    class FakeInboxSmsProvider : ContentProvider() {
        companion object {
            val rows = mutableListOf<FakeInboxRow>()
        }

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = arrayOf("_id", "address", "body", "date", "date_sent", "sub_id")
            val cursor = MatrixCursor(cols)
            val filtered = rows.filter { row ->
                when {
                    selection == null -> true
                    selection.contains("_id > ?") && selectionArgs != null && selectionArgs.size >= 2 -> {
                        val minId = selectionArgs[0].toLongOrNull() ?: 0L
                        val minDate = selectionArgs[1].toLongOrNull() ?: 0L
                        row.id > minId && row.date >= minDate
                    }
                    selection.contains("date >= ?") && selectionArgs != null && selectionArgs.isNotEmpty() -> {
                        val minDate = selectionArgs[0].toLongOrNull() ?: 0L
                        row.date >= minDate
                    }
                    else -> true
                }
            }.let { list ->
                if (sortOrder?.contains("DESC", ignoreCase = true) == true) {
                    list.sortedByDescending { it.id }
                } else {
                    list.sortedBy { it.id }
                }
            }
            filtered.forEach { r ->
                cursor.addRow(arrayOf(r.id, r.address, r.body, r.date, r.dateSent, r.subId))
            }
            return cursor
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        SmsDispatchEngine.resetTestOverrides()
        WalletSmsSender.transport = DefaultWalletSmsTransport
        FakeInboxSmsProvider.rows.clear()
        Robolectric.setupContentProvider(FakeInboxSmsProvider::class.java, Telephony.Sms.CONTENT_URI.authority!!)

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)

        listOf(
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_LICENSE,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_SMS_SENT_PARTS,
            StorageConstants.PREF_WALLET_SMS_PARTS,
            StorageConstants.PREF_INBOX_RECONCILER,
            StorageConstants.PREF_UNAVAILABLE_CARD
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
        FakeInboxSmsProvider.rows.clear()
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
    fun `two Jaib SMS in the same minute on SIM 1 with one dropped broadcast are both recovered with zero duplication`() {
        CardStore.addCards(context, 100, "510111\n510222", SimRouting.SIM1)
        val now = System.currentTimeMillis()
        // Pre-existing old SMS before app started -> sets watermark at _id = 10
        FakeInboxSmsProvider.rows.add(
            FakeInboxRow(10L, "Jaib", "استلمت تحويل 100 ريال من 770000001", now - 30 * 60_000L, now - 30 * 60_000L, 11)
        )
        IncomingSmsReconciler.ensureWatermarkInitialized(context)

        // At 05:53 AM: Message #1 arrives via live SMS_RECEIVED broadcast AND is saved in inbox (_id = 11)
        val msg1Body = "استلمت تحويل 100 ريال من 771111111"
        val msg1Ts = now - 5_000L
        IncomingSmsReconciler.recordBroadcastReceipt(context, "Jaib", "Jaib", msg1Body, msg1Ts, now - 4_500L)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = msg1Body,
                smsTimestamp = msg1Ts,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )
        FakeInboxSmsProvider.rows.add(FakeInboxRow(11L, "Jaib", msg1Body, now - 4_500L, msg1Ts, 11))

        // In the EXACT SAME MINUTE (05:53 AM): Message #2 arrives in inbox (_id = 12), but OS dropped its broadcast!
        val msg2Body = "استلمت تحويل 100 ريال من 772222222"
        val msg2Ts = now - 2_000L
        FakeInboxSmsProvider.rows.add(FakeInboxRow(12L, "Jaib", msg2Body, now - 1_500L, msg2Ts, 11))

        // Run read-only inbox reconciler
        val report = IncomingSmsReconciler.reconcileRecentInbox(context, drainSynchronously = true)
        assertEquals("Exactly the 1 missed same-minute Jaib SMS must be recovered", 1, report.recovered)
        assertEquals("Message #1 must NOT be duplicated", 1, PendingQueue.pending(context).count { it.phone == "771111111" })
        assertEquals("Message #2 must now be queued in PendingQueue", 1, PendingQueue.pending(context).count { it.phone == "772222222" })
        assertEquals("Historical message #10 must NEVER be replayed", 0, PendingQueue.pending(context).count { it.phone == "770000001" })

        // Confirm Message #1 -> drains Message #2 automatically
        val sale1 = PendingQueue.pending(context).first { it.phone == "771111111" }
        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = sale1.id,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = true
        )
        val sale2 = PendingQueue.pending(context).first { it.phone == "772222222" }
        assertEquals("PROCESSING", sale2.state)
        assertTrue(sale2.allocatedCard.isNotBlank())
        assertTrue(sale1.allocatedCard != sale2.allocatedCard)

        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = sale2.id,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = true
        )
        assertTrue("Both same-minute Jaib sales completed cleanly", PendingQueue.pending(context).isEmpty())
        assertEquals(2, OperationLog.recent(context, 10).count { it.status == "SUCCESS" })
    }

    @Test
    fun `Jaib SMS failures (unresolved SIM, denied permission, missing stock) never vanish silently and always appear in review log`() {
        val now = System.currentTimeMillis()

        // 1) Null SIM extras on Jaib SMS -> falls back cleanly to default SIM (never fails with SIM-detection error)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = "استلمت تحويل 100 ريال من 773333333",
                smsTimestamp = now,
                resolvedSim = null,
                resolvedSubId = null,
                drainSynchronously = true
            )
        )
        val noStockFallbackLog = OperationLog.recent(context, 10).firstOrNull { it.phone == "773333333" && it.status == "REVIEW" }
        assertTrue("Jaib SMS without SIM extras should still be processed on default SIM and logged to REVIEW when stock is missing", noStockFallbackLog != null)
        assertEquals(100, noStockFallbackLog!!.amount)
        assertEquals(SimRouting.DEFAULT_SIM, noStockFallbackLog.sim)

        // 2) Missing stock with UnavailableCardManager enabled -> STILL logged in REVIEW (never zero trace)
        UnavailableCardManager.setEnabled(context, true)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = "استلمت تحويل 250 ريال من 774444444",
                smsTimestamp = now + 1_000L,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )
        val noStockLog = OperationLog.recent(context, 10).firstOrNull { it.phone == "774444444" && it.status == "REVIEW" }
        assertTrue("Out-of-stock Jaib SMS must appear in REVIEW even when UnavailableCardManager is enabled", noStockLog != null)
        assertEquals(250, noStockLog!!.amount)

        // 3) Denied SEND_SMS permission on Jaib SMS -> logged in OperationLog.review
        shadowOf(app).denyPermissions(Manifest.permission.SEND_SMS)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = "استلمت تحويل 100 ريال من 775555555",
                smsTimestamp = now + 2_000L,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )
        val deniedLog = OperationLog.recent(context, 10).firstOrNull { it.phone == "775555555" && it.status == "REVIEW" }
        assertTrue("Permission-denied Jaib SMS must be logged to REVIEW", deniedLog != null)
        assertTrue(deniedLog!!.error.contains("صلاحية إرسال"))
    }

    @Test
    fun `reprocessReviewOperationNow turns a logged REVIEW message into a live SIM 1 card delivery`() {
        CardStore.addCards(context, 100, "610111", SimRouting.SIM1)

        // Simulate a Jaib message that originally landed in REVIEW with no card dispensed
        OperationLog.review(context, 100, "776666666", "تعذر تحديد شريحة SIM تلقائياً", "استلمت تحويل 100 ريال من 776666666", SimRouting.SIM1)
        val reviewOp = OperationLog.recent(context, 10).first { it.phone == "776666666" && it.status == "REVIEW" }

        val res = CardQueueProcessor.reprocessReviewOperationNow(
            context = context,
            op = reviewOp,
            targetPhone = reviewOp.phone,
            targetAmount = reviewOp.amount,
            targetSim = SimRouting.SIM1,
            drainSynchronously = true
        )
        assertTrue("Reprocessing review operation must succeed", res.success)

        val inFlight = PendingQueue.pending(context).firstOrNull { it.phone == "776666666" }
        assertTrue("Reprocessed operation must be active in PendingQueue", inFlight != null)
        assertEquals("PROCESSING", inFlight!!.state)
        assertEquals("610111", inFlight.allocatedCard)

        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = inFlight.id,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = true
        )
        assertTrue(PendingQueue.pending(context).isEmpty())
        assertTrue(CardStore.sales(context, SimRouting.SIM1).any { it.phone == "776666666" && it.card == "610111" })
    }

    @Test
    fun `post-broadcast burst lookback catches same-minute sibling SMS even when watermark was not initialized yet`() {
        CardStore.addCards(context, 100, "710111\n710222", SimRouting.SIM1)
        val now = System.currentTimeMillis()
        // Old historical SMS from 45 minutes ago -> must NOT be replayed by 5-minute burst lookback
        FakeInboxSmsProvider.rows.add(
            FakeInboxRow(100L, "Jaib", "استلمت تحويل 100 ريال من 770009999", now - 45 * 60_000L, now - 45 * 60_000L, 11)
        )
        // Burst at 05:53 AM: BOTH rows are already in inbox before watermark was ever initialized
        val msg1Body = "استلمت تحويل 100 ريال من 771110001"
        val msg2Body = "استلمت تحويل 100 ريال من 772220002"
        FakeInboxSmsProvider.rows.add(FakeInboxRow(101L, "Jaib", msg1Body, now - 4_000L, now - 4_500L, 11))
        FakeInboxSmsProvider.rows.add(FakeInboxRow(102L, "Jaib", msg2Body, now - 2_000L, now - 2_500L, 11))

        // Broadcast arrived only for msg1 (records receipt + ingests msg1)
        IncomingSmsReconciler.recordBroadcastReceipt(context, "Jaib", "Jaib", msg1Body, now - 4_500L, now - 4_000L)
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = msg1Body,
                smsTimestamp = now - 4_500L,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )

        // Post-broadcast check runs with 5-minute burstLookbackMs (watermark wasn't seeded beforehand!)
        val report = IncomingSmsReconciler.reconcileRecentInbox(
            context = context,
            forceLookbackRecent = false,
            drainSynchronously = true,
            burstLookbackMs = 5L * 60L * 1000L
        )
        assertEquals("Missed sibling SMS #102 must be recovered immediately", 1, report.recovered)
        assertEquals("Historical SMS #100 must NOT be replayed", 0, PendingQueue.pending(context).count { it.phone == "770009999" })
        assertEquals("Message #101 must NOT be duplicated", 1, PendingQueue.pending(context).count { it.phone == "771110001" })
        assertEquals("Sibling SMS #102 must be queued", 1, PendingQueue.pending(context).count { it.phone == "772220002" })
    }

    @Test
    fun `confirmed SMS callback guarantees card is deleted from stock file and permanently locked against reuse`() {
        CardStore.addCards(context, 100, "810111\n810222", SimRouting.SIM1)
        val now = System.currentTimeMillis()
        assertTrue(
            SmsReceiver.ingestIncomingSms(
                context = context,
                originating = "Jaib",
                displayOriginating = "Jaib",
                rawBody = "استلمت تحويل 100 ريال من 778881111",
                smsTimestamp = now,
                resolvedSim = SimRouting.SIM1,
                resolvedSubId = 11,
                drainSynchronously = true
            )
        )
        val pending = PendingQueue.pending(context).first { it.phone == "778881111" }
        assertEquals("810111", pending.allocatedCard)

        // Even if the stock file somehow still contained the card mid-flight, RESULT_OK must delete & lock it.
        val stockFile = File(File(File(context.filesDir, StorageConstants.CARDS_ROOT_DIR), "sim1"), "100.txt")
        stockFile.writeText("810111\n810222\n")

        SmsSentReceiver().handleSentCallback(
            context = context,
            queueId = pending.id,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK,
            drainSynchronously = true
        )

        assertTrue("Confirmed card must be removed from stock file", !CardStore.cards(context, 100, SimRouting.SIM1).contains("810111"))
        assertEquals("Remaining stock must contain only untouched card", listOf("810222"), CardStore.cards(context, 100, SimRouting.SIM1))
        assertEquals("Sale must be recorded exactly once", 1, CardStore.sales(context, SimRouting.SIM1).count { it.card == "810111" })
        assertEquals("Permanently consumed card must not be re-added", 0, CardStore.addCards(context, 100, "810111", SimRouting.SIM1))
    }
}
