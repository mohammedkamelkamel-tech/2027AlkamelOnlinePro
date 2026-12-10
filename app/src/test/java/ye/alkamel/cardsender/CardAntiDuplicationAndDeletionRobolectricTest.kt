package ye.alkamel.cardsender

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.Uri
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CardAntiDuplicationAndDeletionRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context

    private val sentWalletCards = Collections.synchronizedList(mutableListOf<Pair<String, String>>())

    private val walletTemplate = """
        استلمت 100.00
        من محمد كامل
        رصيدك1,191.64 ر.ي
    """.trimIndent()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        sentWalletCards.clear()

        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.DELAYED_TRANSFERS_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
        context.deleteDatabase(StorageConstants.SMS_ARCHIVE_DB_NAME)

        listOf(
            StorageConstants.PREF_CONFIRMED_SALE_COUNTS,
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_MESSAGE_SETTINGS,
            StorageConstants.PREF_DELAYED_SMS_PARTS,
            StorageConstants.PREF_WALLET_SMS_PARTS,
            StorageConstants.PREF_WALLET_CARD_LOCKS,
            StorageConstants.PREF_COLLECT_WIN,
            StorageConstants.PREF_REWARD_SMS_PARTS,
            StorageConstants.PREF_SETTINGS
        ).forEach { pref ->
            context.getSharedPreferences(pref, Context.MODE_PRIVATE).edit().clear().commit()
        }

        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)

        shadowOf(app).grantPermissions(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.POST_NOTIFICATIONS
        )

        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.DEFAULT_SIM)

        WalletSmsSender.transport = object : WalletSmsTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                operationUid: String
            ): CardSendResult {
                sentWalletCards.add(operationUid to message)
                return CardSendResult(true)
            }
        }
        DelayedTransferSmsSender.transport = object : DelayedTransferTransport {
            override fun send(
                context: Context,
                phone: String,
                message: String,
                subscriptionId: Int,
                recordType: String,
                recordId: String
            ): CardSendResult = CardSendResult(true)
        }
    }

    @After
    fun tearDown() {
        WalletSmsSender.transport = DefaultWalletSmsTransport
        DelayedTransferSmsSender.transport = DefaultDelayedTransferTransport
        AutoWalletCardLock.syncFromDb(context, emptySet())
    }

    @Test
    fun concurrentCrossEngineAllocation_neverDuplicatesAnyCard() {
        val initialCards = (1..12).map { "9001000${it.toString().padStart(2, '0')}" }
        assertEquals(12, CardStore.addCards(context, 100, initialCards.joinToString("\n")))

        val walletId = AutoWalletDb(context).use { db ->
            val id = db.insertWallet(
                name = "محفظة سريعة",
                senderAddress = "FastWallet",
                sampleMessage = walletTemplate,
                enabled = true
            )
            for (i in 1..6) {
                db.insertSubscriber(
                    walletId = id,
                    extractedName = "مشترك رقم $i",
                    phone = "77100000$i",
                    sourceMessage = "استلمت 100.00\nمن مشترك رقم $i\nرصيدك 500.00 ر.ي"
                )
            }
            id
        }
        assertTrue(walletId > 0)

        val legacyClaimed = Collections.synchronizedList(mutableListOf<String>())
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(12)
        val pool = Executors.newFixedThreadPool(12)

        try {
            // 6 threads drawing via CardStore.takeFirstCard (legacy/delayed/loan/contest/reward path)
            repeat(6) {
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        CardStore.takeFirstCard(context, 100, SimRouting.DEFAULT_SIM)?.let {
                            legacyClaimed.add(it)
                        }
                    } finally {
                        doneGate.countDown()
                    }
                }
            }
            // 6 threads simultaneously processing distinct incoming AutoWallet transfers
            for (i in 1..6) {
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        val body = "استلمت 100.00\nمن مشترك رقم $i\nرصيدك 500.00 ر.ي"
                        WalletTransferEngine.handleIncomingSms(
                            context = context,
                            originating = "FastWallet",
                            displayOriginating = "FastWallet",
                            rawBody = body,
                            smsTimestamp = 1_700_000_000_000L + i * 1_000L,
                            sim = SimRouting.DEFAULT_SIM,
                            subscriptionId = 11
                        )
                    } finally {
                        doneGate.countDown()
                    }
                }
            }

            startGate.countDown()
            assertTrue("Concurrent threads should finish cleanly without deadlock", doneGate.await(15, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }

        val walletOps = AutoWalletDb(context).use { it.getOperations(walletId = walletId) }
        val walletClaimed = walletOps.map { it.cardNumber }.filter { it.isNotBlank() }

        assertEquals(6, legacyClaimed.size)
        assertEquals(6, walletClaimed.size)

        val allClaimed = legacyClaimed + walletClaimed
        assertEquals(
            "Every single claimed card across both engines MUST be strictly unique (zero duplicates)",
            12,
            allClaimed.toSet().size
        )

        // Confirm all wallet SMS deliveries and verify all 12 cards are permanently deleted from stock.
        walletOps.forEach { op ->
            WalletSmsSentReceiver().handleSentCallback(
                app = context,
                operationUid = op.operationUid,
                partIndex = 0,
                partCount = 1,
                sendResultCode = Activity.RESULT_OK
            )
        }
        assertEquals("All 12 dispensed cards must be deleted from stock", 0, CardStore.count(context, 100))
        allClaimed.forEach { card ->
            assertTrue("Card $card must be permanently marked allocated/sold", CardStore.isCardAllocatedOrSold(context, card))
            assertEquals("Re-importing sent card $card must be blocked", 0, CardStore.addCards(context, 100, card))
        }
    }

    @Test
    fun confirmedWalletAndLegacySend_permanentlyDeletesCardAndStripsDuplicateFileLines() {
        assertEquals(2, CardStore.addCards(context, 100, "555111222\n555111333"))

        // Legacy pop removes card immediately from stock and blocks return/re-import
        val drawn = CardStore.takeFirstCard(context, 100, SimRouting.DEFAULT_SIM)
        assertEquals("555111222", drawn)
        assertFalse(CardStore.cards(context, 100).contains("555111222"))
        assertTrue(CardStore.isCardAllocatedOrSold(context, "555111222"))

        CardStore.returnCard(context, 100, "555111222")
        assertFalse("Allocated card must NEVER be returned to stock", CardStore.cards(context, 100).contains("555111222"))
        assertEquals("Allocated card must NEVER be re-imported", 0, CardStore.addCards(context, 100, "555111222"))

        // Even if a stock file were externally restored with duplicate copies of the same card,
        // CardStore.deleteCard must strip ALL occurrences atomically.
        val stockFile = File(File(context.filesDir, StorageConstants.CARDS_ROOT_DIR), "sim1/100.txt")
        stockFile.writeText("555111333\n555111333\n555111444\n")
        assertTrue(CardStore.deleteCard(context, 100, "555111333"))
        assertEquals(listOf("555111444"), CardStore.cards(context, 100))
    }

    @Test
    fun duplicateSmsAndManualResend_neverDrawOrDispatchSecondCard() {
        assertEquals(3, CardStore.addCards(context, 100, "7770001\n7770002\n7770003"))

        // Atomic SmsDedup check
        assertTrue(SmsDedup.tryMarkProcessed(context, "fp_unique_1"))
        assertFalse(SmsDedup.tryMarkProcessed(context, "fp_unique_1"))

        val walletId = AutoWalletDb(context).use { db ->
            val id = db.insertWallet(
                name = "محفظة أمان",
                senderAddress = "SafeWallet",
                sampleMessage = walletTemplate,
                enabled = true
            )
            db.insertSubscriber(
                walletId = id,
                extractedName = "سالم علي",
                phone = "772223344",
                sourceMessage = "استلمت 100.00\nمن سالم علي\nرصيدك 900.00 ر.ي"
            )
            id
        }

        val smsBody = "استلمت 100.00\nمن سالم علي\nرصيدك 900.00 ر.ي"
        val ts = 1_710_000_000_000L

        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "SafeWallet",
                displayOriginating = "SafeWallet",
                rawBody = smsBody,
                smsTimestamp = ts,
                sim = SimRouting.DEFAULT_SIM,
                subscriptionId = 11
            )
        )
        // Exact duplicate replay must be handled idempotently with zero extra SMS sent
        assertTrue(
            WalletTransferEngine.handleIncomingSms(
                context = context,
                originating = "SafeWallet",
                displayOriginating = "SafeWallet",
                rawBody = smsBody,
                smsTimestamp = ts,
                sim = SimRouting.DEFAULT_SIM,
                subscriptionId = 11
            )
        )
        assertEquals("Duplicate SMS must NEVER dispatch a second card", 1, sentWalletCards.size)

        val op = AutoWalletDb(context).use { it.getOperations(walletId = walletId).single() }
        val originalCard = op.cardNumber
        assertEquals("7770001", originalCard)

        // Simulate definite radio-off send failure (card remains untouched in stock)
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = op.operationUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = SmsManager.RESULT_ERROR_RADIO_OFF
        )
        // Manually resend: must reuse the EXACT same card (7770001), never drawing 7770002
        val resend = WalletTransferEngine.resendOperation(context, op.operationUid)
        assertTrue(resend.success)
        val afterResendOp = AutoWalletDb(context).use { it.getOperationByUid(op.operationUid) }
        assertEquals(originalCard, afterResendOp?.cardNumber)

        // Confirm delivery -> original card deleted, other 2 cards still intact
        WalletSmsSentReceiver().handleSentCallback(
            app = context,
            operationUid = op.operationUid,
            partIndex = 0,
            partCount = 1,
            sendResultCode = Activity.RESULT_OK
        )
        assertEquals(listOf("7770002", "7770003"), CardStore.cards(context, 100))
        assertTrue(CardStore.isCardAllocatedOrSold(context, originalCard))

        // Attempting to resend an already-SUCCESS operation must be rejected
        assertFalse(WalletTransferEngine.resendOperation(context, op.operationUid).success)
    }

    @Test
    fun replayedRejectedDelayedTransferAlert_neverDispatchesSecondCard() {
        assertEquals(2, CardStore.addCards(context, 100, "8880001\n8880002"))
        val t0 = System.currentTimeMillis() - 15 * 60_000L

        val manual = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "773334455",
            amount = 100,
            sim = SimRouting.DEFAULT_SIM,
            nowMillis = t0
        )
        assertTrue(manual.success)
        assertEquals("8880001", manual.card)
        assertEquals(listOf("8880002"), CardStore.cards(context, 100))

        // Delayed transfer alert arrives 10 minutes later
        val fp = "legacy:jaib:773334455:100:$t0"
        val interceptedFirst = DelayedTransferManager.interceptIfGuarded(
            context = context,
            phone = "773334455",
            amount = 100,
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            senderLabel = "Jaib",
            rawBody = "تم استلام 100 ريال من 773334455",
            fingerprint = fp,
            receivedAtMillis = t0 + 10 * 60_000L
        )
        assertTrue(interceptedFirst)
        val alert = DelayedTransferManager.pendingAlerts(context).single()

        // Operator rejects sending a second card
        assertTrue(DelayedTransferManager.rejectAlert(context, alert.id).success)
        assertTrue(DelayedTransferManager.pendingAlerts(context).isEmpty())

        // Replaying the EXACT same delayed SMS fingerprint must still be blocked & never send a second card
        val interceptedReplay = DelayedTransferManager.interceptIfGuarded(
            context = context,
            phone = "773334455",
            amount = 100,
            sim = SimRouting.DEFAULT_SIM,
            subscriptionId = 11,
            senderLabel = "Jaib",
            rawBody = "تم استلام 100 ريال من 773334455",
            fingerprint = fp,
            receivedAtMillis = t0 + 11 * 60_000L
        )
        assertTrue("Replaying an already-rejected alert fingerprint must remain blocked", interceptedReplay)
        assertEquals("Remaining stock card must stay untouched", listOf("8880002"), CardStore.cards(context, 100))
    }

    @Test
    fun rewardManager_defaultSimInvalidSubId_dispatchesEligibleGiftWithoutDuplication() {
        // Simulate a device where defaultSmsSubscriptionId is INVALID_SUBSCRIPTION_ID (-1)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        RewardManager.setEnabled(context, true)
        assertTrue(RewardManager.saveRule(context, purchaseAmount = 100, requiredCount = 2, giftAmount = 100))

        // Customer reaches threshold while stock is empty, with INVALID_SUBSCRIPTION_ID (-1)
        assertTrue(
            RewardManager.recordPurchaseAll(
                context = context,
                phoneRaw = "774445566",
                purchaseAmount = 100,
                sim = SimRouting.DEFAULT_SIM,
                subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
            ).isEmpty()
        )
        assertTrue(
            RewardManager.recordPurchaseAll(
                context = context,
                phoneRaw = "774445566",
                purchaseAmount = 100,
                sim = SimRouting.DEFAULT_SIM,
                subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
            ).isEmpty()
        )

        // Replenish stock and process eligible customers
        assertEquals(2, CardStore.addCards(context, 100, "6660001\n6660002"))
        val gifts = RewardManager.processEligible(context)
        assertEquals("Eligible customer with default-SIM subId=-1 must receive gift", 1, gifts.size)
        val gift = gifts.single()
        assertEquals("6660001", gift.card)
        assertEquals(SimRouting.DEFAULT_SIM, gift.sim)
        assertFalse(CardStore.cards(context, 100).contains("6660001"))

        // Calling processEligible again while gift is pending must NEVER duplicate it
        assertTrue(RewardManager.processEligible(context).isEmpty())
        assertEquals(listOf("6660002"), CardStore.cards(context, 100))

        // Confirm gift delivery -> permanently consumed & history recorded
        RewardManager.finishGift(context, gift.id, true)
        assertTrue(CardStore.isCardAllocatedOrSold(context, "6660001"))
        assertEquals(0, CardStore.addCards(context, 100, "6660001"))
        assertEquals(1, RewardManager.history(context).size)
    }

    @Test
    fun defaultSimNullSafety_andDelayedTransferBackupRoundTrip() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        assertEquals(null, SimRouting.subscriptionIdFromIntent(null))
        val route = SimRouting.resolveForSending(context, 2, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        assertTrue(route.isValid)
        assertEquals(SimRouting.DEFAULT_SIM, route.sim)
        assertNotNull(SimRouting.smsManagerForSubscription(context, SubscriptionManager.INVALID_SUBSCRIPTION_ID))

        // Verify BackupManager preserves DelayedTransferManager records
        assertEquals(1, CardStore.addCards(context, 100, "3330001"))
        val dispatch = DelayedTransferManager.dispatchManualCard(
            context = context,
            rawPhone = "775556677",
            amount = 100,
            sim = SimRouting.DEFAULT_SIM,
            nowMillis = System.currentTimeMillis()
        )
        assertTrue(dispatch.success)

        val backupZip = File(context.cacheDir, "test_delayed_backup.zip")
        BackupManager.createBackupToFile(context, backupZip)
        assertTrue(backupZip.length() > 0L)

        // Wipe local delayed transfers file and restore from backup ZIP
        File(context.filesDir, StorageConstants.DELAYED_TRANSFERS_FILE).delete()
        assertTrue(DelayedTransferManager.manualDispatches(context).isEmpty())

        val restored = BackupManager.restoreBackup(context, Uri.fromFile(backupZip))
        assertTrue("Backup restore must succeed: $restored", restored is BackupManager.Result.Success)
        val restoredRecords = DelayedTransferManager.manualDispatches(context)
        assertEquals(1, restoredRecords.size)
        assertEquals("3330001", restoredRecords.single().card)
        backupZip.delete()
    }
}
