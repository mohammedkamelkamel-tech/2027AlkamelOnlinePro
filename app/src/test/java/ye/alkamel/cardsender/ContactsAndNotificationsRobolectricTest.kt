package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.components.QuickCardDispatcher
import ye.alkamel.cardsender.ui.components.QuickSendCardBottomSheet
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.screens.NotificationsCenterScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class ContactsAndNotificationsRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
        AppNotificationCenter.clearReadState(context)
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        context.getSharedPreferences(StorageConstants.PREF_COLLECT_WIN, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(StorageConstants.PREF_STOCK_ALERTS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(StorageConstants.PREF_CONFIRMED_SALE_COUNTS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
        // Disable default low-stock thresholds for clean deterministic notification counts unless explicitly enabled
        listOf(1, 2).forEach { sim ->
            CardStore.categories(context, sim).forEach { cat ->
                StockNotification.setThreshold(context, cat, 0, sim)
            }
        }
    }

    @Test
    fun `normalizePhone cleans spaces dashes symbols international prefixes and Arabic digits`() {
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("+967 772-072-056"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("00967 772 072 056"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("967772072056"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("0772072056"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("(772) 072-056"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("٠٧٧٢٠٧٢٠٥٦"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("+٩٦٧ ٧٧٢-٠٧٢-٠٥٦"))
    }

    @Test
    fun `QuickSendCardBottomSheet displays 772072056 placeholder and contacts picker button`() {
        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                QuickSendCardBottomSheet(
                    initialSim = 1,
                    onDismiss = {},
                    onDispatched = {}
                )
            }
        }

        composeRule.onNodeWithTag("quick_send_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_send_phone_input").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_send_pick_contact_btn").assertIsDisplayed()
        composeRule.onNodeWithText("772072056").assertIsDisplayed()
    }

    @Test
    fun `AppNotificationCenter aggregates all categories and tracks read state accurately`() {
        // 1) Active Loan
        repeat(10) { SaleCounter.recordConfirmed(context, "772072056") }
        val loanId = LoanManager.createPending(context, "772072056", 1)!!
        LoanManager.attachCard(context, loanId, "1009988")
        LoanManager.finishRequest(context, loanId, true)

        // 2) Reward delivered
        CardStore.addCards(context, 100, "1005566", 1)
        RewardManager.setEnabled(context, true)
        RewardManager.saveRule(context, 250, 1, 100, RewardManager.RuleType.CUSTOM_CATEGORY)
        val gift = RewardManager.recordPurchase(context, "772072056", 250, 1, 1)!!
        RewardManager.finishGift(context, gift.id, true)

        // 3) Unrecognized transfer / SMS review
        OperationLog.review(context, 0, "772072056", "صيغة رسالة غير مفهومة", "نص غير معروف", 1)

        // 4) Unsent card in PendingQueue (REVIEW) + Failed send in OperationLog
        assertTrue(PendingQueue.enqueue(context, "fp_err_1", 250, "772072056", 1, 1))
        val pendingRow = PendingQueue.pending(context).first()
        PendingQueue.markForReview(context, pendingRow.id, "فشل الاتصال بالشبكة")

        val opId = OperationLog.start(context, 500, "772072056", "5001122", "", 1)
        OperationLog.finish(context, opId, false, "انقطاع الإرسال")

        // 5) Low stock alert
        StockNotification.setThreshold(context, 250, 5, 1)

        val all = AppNotificationCenter.loadAll(context)
        assertTrue(all.any { it.category == NotificationCategory.LOANS && it.target == NotificationTarget.LOANS })
        assertTrue(all.any { it.category == NotificationCategory.REWARDS && it.target == NotificationTarget.REWARDS })
        assertTrue(all.any { it.category == NotificationCategory.UNRECOGNIZED_TRANSFERS && it.target == NotificationTarget.SMS_REVIEW })
        assertTrue(all.any { it.category == NotificationCategory.SEND_ERRORS && it.target == NotificationTarget.SMS_REVIEW })
        assertTrue(all.any { it.category == NotificationCategory.LOW_STOCK && it.target == NotificationTarget.STOCK_ALERTS })

        val initialUnread = AppNotificationCenter.unreadCount(context)
        assertEquals(all.size, initialUnread)
        assertTrue(initialUnread >= 6)

        // Mark one notification read -> unread count decrements by 1
        val firstId = all.first().id
        AppNotificationCenter.markRead(context, firstId)
        assertEquals(initialUnread - 1, AppNotificationCenter.unreadCount(context))
        assertTrue(AppNotificationCenter.loadAll(context).first { it.id == firstId }.isRead)

        // Mark all read -> unread count becomes 0
        AppNotificationCenter.markAllRead(context, all.map { it.id })
        assertEquals(0, AppNotificationCenter.unreadCount(context))
        assertFalse(AppNotificationCenter.loadAll(context).any { !it.isRead })
    }

    @Test
    fun `NotificationsCenterScreen filters items marks read and navigates to target route`() {
        // Seed a loan notification and an unrecognized transfer notification
        repeat(10) { SaleCounter.recordConfirmed(context, "772072056") }
        val loanId = LoanManager.createPending(context, "772072056", 1)!!
        LoanManager.finishRequest(context, loanId, true)
        OperationLog.review(context, 250, "772072056", "رسالة حوالة غير مفهومة", "نص حوالة", 1)

        val navigatedRoutes = mutableListOf<AppRoute>()
        var dataChangedCalls = 0

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                NotificationsCenterScreen(
                    onBack = {},
                    onNavigateTarget = { navigatedRoutes.add(it) },
                    onDataChanged = { dataChangedCalls++ }
                )
            }
        }

        composeRule.onNodeWithTag("notifications_center_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("notifications_mark_all_read_btn").assertIsDisplayed()

        // Filter to Loans and click the loan item -> opens AppRoute.Loans and marks read
        composeRule.onNodeWithTag("notif_filter_loans").performClick()
        val loanNotifId = "loan_${loanId}_ACTIVE"
        composeRule.onNodeWithTag("notification_item_$loanNotifId").assertIsDisplayed().performClick()

        assertEquals(listOf<AppRoute>(AppRoute.Loans), navigatedRoutes)
        assertEquals(1, dataChangedCalls)
        assertEquals(1, AppNotificationCenter.unreadCount(context))

        // Mark remaining notifications read via header action
        composeRule.onNodeWithTag("notifications_mark_all_read_btn").performClick()
        assertEquals(0, AppNotificationCenter.unreadCount(context))
    }

    @Test
    fun `QuickSendCardBottomSheet allows selecting any denomination when loan toggle is checked`() {
        CardStore.addCards(context, 100, "1001111", 1)
        CardStore.addCards(context, 250, "2502222", 1)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                QuickSendCardBottomSheet(
                    initialSim = 1,
                    initialCategory = 100,
                    onDismiss = {},
                    onDispatched = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Enable loan toggle, then pick category 250 (non-100 exception from Quick Send ONLY)
        composeRule.onNodeWithTag("quick_send_loan_row")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_send_cat_250")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val confirmNode = composeRule.onNodeWithTag("quick_send_confirm_btn")
        val confirmTexts = confirmNode.fetchSemanticsNode().config.getOrElse(
            androidx.compose.ui.semantics.SemanticsProperties.Text
        ) { emptyList() }.map { it.text }
        val loanTexts = composeRule.onNodeWithTag("quick_send_loan_row").fetchSemanticsNode().config.getOrElse(
            androidx.compose.ui.semantics.SemanticsProperties.Text
        ) { emptyList() }.map { it.text }

        assertEquals(
            "confirmTexts=$confirmTexts loanTexts=$loanTexts",
            listOf("تأكيد صرف سلفة ${ye.alkamel.cardsender.ui.theme.ArabicTextFormat.riyal(250)}"),
            confirmTexts
        )
        assertTrue(
            "loanTexts=$loanTexts",
            loanTexts.any {
                it.contains("استثناء يدوي") &&
                    it.contains(ye.alkamel.cardsender.ui.theme.ArabicTextFormat.riyal(250)) &&
                    it.contains(ye.alkamel.cardsender.ui.theme.ArabicTextFormat.riyal(LoanManager.LOAN_AMOUNT))
            }
        )
    }

    @Test
    fun `manual loan supports custom denominations while subscriber self-request stays strictly 100 riyal`() {
        // Subscriber self-request without 10 purchases must still be rejected
        assertEquals(null, LoanManager.createPending(context, "772072056", 1))

        // Owner manual loan from Quick Send allows 250 riyal without requiring 10 purchases
        val manualLoanId = LoanManager.createManualPending(context, "772072056", 1, 250)
        assertTrue(!manualLoanId.isNullOrBlank())
        // Duplicate active/pending loan for same phone is still blocked
        assertEquals(null, LoanManager.createManualPending(context, "772072056", 1, 500))

        LoanManager.attachCard(context, manualLoanId!!, "2509988")
        LoanManager.finishRequest(context, manualLoanId, true)

        val activeCustom = LoanManager.active(context, "772072056")
        assertTrue(activeCustom != null)
        assertEquals(250, activeCustom!!.amount)
        assertTrue(activeCustom.isManual)

        // Manual 100-riyal loan from Quick Send must STILL be marked manual (distinct from subscriber auto request)
        val manual100Id = LoanManager.createManualPending(context, "773334455", 1, 100)!!
        LoanManager.finishRequest(context, manual100Id, true)
        val manual100 = LoanManager.active(context, "773334455")!!
        assertEquals(100, manual100.amount)
        assertTrue(manual100.isManual)

        // Subscriber with 10 purchases using «سلفني» (createPending) strictly receives 100 riyal & SOURCE_AUTO
        repeat(10) { SaleCounter.recordConfirmed(context, "775551122") }
        val subscriberLoanId = LoanManager.createPending(context, "775551122", 1)
        assertTrue(!subscriberLoanId.isNullOrBlank())
        LoanManager.finishRequest(context, subscriberLoanId!!, true)
        val subscriberLoan = LoanManager.active(context, "775551122")!!
        assertEquals(LoanManager.LOAN_AMOUNT, subscriberLoan.amount)
        assertFalse(subscriberLoan.isManual)

        // Backward compatibility: legacy 7-column CSV defaults to 100 riyal AUTO; 8-column non-100 infers MANUAL
        val ledgerFile = File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE)
        ledgerFile.appendText("LN-LEGACY|771112233|1007777|1|2026-01-01 10:00:00|ACTIVE|\n")
        ledgerFile.appendText("LN-V8-CUSTOM|776667788|3004455|1|2026-01-01 10:05:00|ACTIVE||300\n")
        val legacyAuto = LoanManager.active(context, "771112233")!!
        assertEquals(100, legacyAuto.amount)
        assertFalse(legacyAuto.isManual)
        val legacyManual = LoanManager.active(context, "776667788")!!
        assertEquals(300, legacyManual.amount)
        assertTrue(legacyManual.isManual)
    }

    @Test
    fun `LoansScreen displays actual denomination and distinguishes manual vs automatic loan badges`() {
        // 1) Manual custom-denomination loan (250 riyal)
        val manualId = LoanManager.createManualPending(context, "772072056", 1, 250)!!
        LoanManager.attachCard(context, manualId, "2509911")
        LoanManager.finishRequest(context, manualId, true)

        // 2) Subscriber automatic loan (100 riyal)
        repeat(10) { SaleCounter.recordConfirmed(context, "775551122") }
        val autoId = LoanManager.createPending(context, "775551122", 2)!!
        LoanManager.attachCard(context, autoId, "1008822")
        LoanManager.finishRequest(context, autoId, true)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                ye.alkamel.cardsender.ui.screens.LoansScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        fun assertBadgeText(tag: String, expected: String) {
            composeRule.onNode(
                androidx.compose.ui.test.hasTestTag(tag) and
                    androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText(expected))
            ).assertExists()
        }

        assertBadgeText("loan_source_badge_$manualId", "سلفة يدوية")
        assertBadgeText("loan_amount_badge_$manualId", "فئة ${ye.alkamel.cardsender.ui.theme.ArabicTextFormat.riyal(250)}")
        assertBadgeText("loan_source_badge_$autoId", "سلفة تلقائية")
        assertBadgeText("loan_amount_badge_$autoId", "فئة ${ye.alkamel.cardsender.ui.theme.ArabicTextFormat.riyal(100)}")
    }

    @Test
    fun `LoanSmsSentReceiver keeps allocated custom denomination card locked out of stock on SMS failure`() {
        CardStore.addCards(context, 250, "250887766", 1)
        val before250 = CardStore.count(context, 250, 1)
        val before100 = CardStore.count(context, 100, 1)

        val loanId = LoanManager.createManualPending(context, "772072056", 1, 250)!!
        val drawnCard = CardStore.takeFirstCard(context, 250, 1)!!
        LoanManager.attachCard(context, loanId, drawnCard)

        // Default BroadcastReceiver resultCode is 0 (RESULT_CANCELED != Activity.RESULT_OK), simulating SMS send failure
        val receiver = LoanSmsSentReceiver()
        val intent = android.content.Intent(context, LoanSmsSentReceiver::class.java).apply {
            putExtra("loan_id", loanId)
            putExtra("loan_phone", "772072056")
            putExtra("loan_card", drawnCard)
            putExtra("loan_sim", 1)
            putExtra("loan_amount", 250)
        }
        receiver.onReceive(context, intent)

        // Strict non-duplication guarantee: once drawn & submitted to Telephony, the card is NEVER returned to stock.
        assertEquals(before250 - 1, CardStore.count(context, 250, 1))
        assertEquals(before100, CardStore.count(context, 100, 1))
        assertEquals(null, LoanManager.active(context, "772072056"))
    }

    @Test
    fun `normalizePhone handles all Yemeni mobile prefixes country codes bidi marks and spaces`() {
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("\u202A+967 772 072 056\u202C"))
        assertEquals("712345678", QuickCardDispatcher.normalizePhone("00967 071-234-5678"))
        assertEquals("732345678", QuickCardDispatcher.normalizePhone("+967 073 234 5678"))
        assertEquals("702345678", QuickCardDispatcher.normalizePhone("0702345678"))
        assertEquals("782345678", QuickCardDispatcher.normalizePhone("782 345 678"))
        assertEquals("712345678", QuickCardDispatcher.normalizePhone("00967712345678"))
        assertEquals("732345678", QuickCardDispatcher.normalizePhone("967732345678"))
        assertEquals("782345678", QuickCardDispatcher.normalizePhone("٠٧٨٢٣٤٥٦٧٨"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("۰۹۶۷-۷۷۲-۰۷۲-۰۵۶"))
        assertEquals("772072056", QuickCardDispatcher.normalizePhone("00772072056"))
    }

    @Test
    fun `extractPhoneFromContactUri handles Phone table URIs Contacts table CONTACT_ID queries lookup URIs tel URIs and extras`() {
        val fakeProvider = object : android.content.ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: android.net.Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): android.database.Cursor {
                val path = uri.path.orEmpty()
                return when {
                    // 1) General Contacts table URI (content://com.android.contacts/contacts/55) -> returns CONTACT_ID only
                    path == "/contacts/55" -> {
                        if (projection?.contains(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER) == true) {
                            throw IllegalArgumentException("Invalid column data1")
                        }
                        android.database.MatrixCursor(arrayOf(android.provider.ContactsContract.Contacts._ID)).apply {
                            addRow(arrayOf("55"))
                        }
                    }
                    // 2) Phone.CONTENT_URI queried by CONTACT_ID = 55 -> returns landline + Persian/international Yemeni mobile
                    path == "/data/phones" && selection?.contains(android.provider.ContactsContract.CommonDataKinds.Phone.CONTACT_ID) == true &&
                        selectionArgs?.firstOrNull() == "55" -> {
                        android.database.MatrixCursor(
                            arrayOf(
                                android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                                android.provider.ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
                            )
                        ).apply {
                            addRow(arrayOf("01-445566", ""))
                            addRow(arrayOf("+۹۶۷ ۷۷۲-۰۷۲-۰۵۶", "+967772072056"))
                        }
                    }
                    // 2b) Phone.CONTENT_URI queried by LOOKUP_KEY = 0r9-ONLYKEY (no numeric contact ID in URI)
                    path == "/data/phones" && selection?.contains(android.provider.ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY) == true &&
                        selectionArgs?.firstOrNull() == "0r9-ONLYKEY" -> {
                        android.database.MatrixCursor(
                            arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                        ).apply {
                            addRow(arrayOf("٠٠٩٦٧ ٧٠١ ٢٣٤ ٥٦٧"))
                        }
                    }
                    // 2c) Phone.CONTENT_URI queried by RAW_CONTACT_ID = 77
                    path == "/data/phones" && selection?.contains(android.provider.ContactsContract.Data.RAW_CONTACT_ID) == true &&
                        selectionArgs?.firstOrNull() == "77" -> {
                        android.database.MatrixCursor(
                            arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                        ).apply {
                            addRow(arrayOf("+967 781-112-233"))
                        }
                    }
                    // 3) Simulate MIUI/HyperOS returning a Contacts lookup URI where data1 column throws!
                    path.startsWith("/contacts/lookup/0r1-ABC") -> {
                        if (projection?.contains(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER) == true) {
                            throw IllegalArgumentException("Invalid column data1")
                        }
                        android.database.MatrixCursor(arrayOf(android.provider.ContactsContract.Contacts._ID)).apply {
                            addRow(arrayOf("42"))
                        }
                    }
                    // 4) Contacts/{id}/data sub-directory returns blank row + short landline + valid Yemeni mobile (+967 71...)
                    path.endsWith("/data") -> {
                        android.database.MatrixCursor(
                            arrayOf(
                                android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                                android.provider.ContactsContract.Data.MIMETYPE
                            )
                        ).apply {
                            addRow(arrayOf("", android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE))
                            addRow(arrayOf("01-234567", android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE))
                            addRow(arrayOf("+967 712-345-678", android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE))
                        }
                    }
                    // 5) Direct Phone data URI with Phone.NUMBER directly (content://com.android.contacts/data/123)
                    path == "/data/123" -> {
                        android.database.MatrixCursor(
                            arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                        ).apply {
                            addRow(arrayOf("00967 73-456-7890"))
                        }
                    }
                    // 6) Direct Phone data URI with NORMALIZED_NUMBER only
                    path.startsWith("/data/phones/") -> {
                        android.database.MatrixCursor(
                            arrayOf(
                                android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                                android.provider.ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
                            )
                        ).apply {
                            addRow(arrayOf("", "+967782345678"))
                        }
                    }
                    else -> android.database.MatrixCursor(arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER))
                }
            }
            override fun getType(uri: android.net.Uri): String? = when {
                uri.path == "/data/123" -> android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                uri.path == "/contacts/55" -> android.provider.ContactsContract.Contacts.CONTENT_ITEM_TYPE
                else -> null
            }
            override fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? = null
            override fun delete(uri: android.net.Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: android.net.Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
            android.provider.ContactsContract.AUTHORITY,
            fakeProvider
        )

        // 1) Direct Phone table URI -> reads Phone.NUMBER directly
        val directPhoneUri = android.net.Uri.parse("content://${android.provider.ContactsContract.AUTHORITY}/data/123")
        assertEquals("734567890", QuickCardDispatcher.extractPhoneFromContactUri(context, directPhoneUri))

        // 2) General Contacts table URI -> extracts CONTACT_ID=55 -> queries Phone.CONTENT_URI -> picks 772072056 over landline
        val contactsTableUri = android.net.Uri.parse("content://${android.provider.ContactsContract.AUTHORITY}/contacts/55")
        assertEquals("772072056", QuickCardDispatcher.extractPhoneFromContactUri(context, contactsTableUri))

        // 2b) Lookup-only URI without numeric ID -> parses LOOKUP_KEY from path -> queries Phone.CONTENT_URI -> normalizes Arabic digits
        val lookupOnlyUri = android.net.Uri.parse("content://${android.provider.ContactsContract.AUTHORITY}/contacts/lookup/0r9-ONLYKEY")
        assertEquals("701234567", QuickCardDispatcher.extractPhoneFromContactUri(context, lookupOnlyUri))

        // 2c) RawContacts URI -> extracts RAW_CONTACT_ID=77 -> queries Phone.CONTENT_URI
        val rawContactUri = android.net.Uri.parse("content://${android.provider.ContactsContract.AUTHORITY}/raw_contacts/77")
        assertEquals("781112233", QuickCardDispatcher.extractPhoneFromContactUri(context, rawContactUri))

        // 3) MIUI/HyperOS Contacts lookup URI -> resolves valid 71xxxxxxx mobile without failing!
        val lookupUri = android.net.Uri.parse("content://${android.provider.ContactsContract.AUTHORITY}/contacts/lookup/0r1-ABC/42")
        assertEquals("712345678", QuickCardDispatcher.extractPhoneFromContactUri(context, lookupUri))

        // 4) Direct phone data URI where only NORMALIZED_NUMBER is populated -> resolves 78xxxxxxx
        val dataUri = android.net.Uri.parse("content://${android.provider.ContactsContract.AUTHORITY}/data/phones/99")
        assertEquals("782345678", QuickCardDispatcher.extractPhoneFromContactUri(context, dataUri))

        // 5) Direct tel: URI
        val telUri = android.net.Uri.parse("tel:+967%20732-345-678")
        assertEquals("732345678", QuickCardDispatcher.extractPhoneFromContactUri(context, telUri))

        // 6) ClipData URI fallback (when data.data is null on OEM contact pickers)
        val clipIntent = android.content.Intent().apply {
            clipData = android.content.ClipData.newRawUri("contact", directPhoneUri)
        }
        assertEquals("734567890", QuickCardDispatcher.extractPhoneFromPickerResult(context, clipIntent))

        // 7) Intent extra fallback
        val extraIntent = android.content.Intent().apply {
            putExtra("phone", "00967 702 345 678")
        }
        assertEquals("702345678", QuickCardDispatcher.extractPhoneFromPickerResult(context, extraIntent))
    }

    @Test
    fun `QuickSendCardBottomSheet displays all configured and on-disk CardStore categories beyond 8 with accurate stock counts`() {
        val allCats = listOf(99, 100, 145, 150, 200, 245, 250, 300, 400, 500, 750, 1000)
        allCats.forEach { cat ->
            CardStore.addCategory(context, cat, 1)
            CardStore.addCards(context, cat, "${cat}00001\n${cat}00002", 1)
        }
        // Also simulate an on-disk stocked category file (1500.txt) and an empty on-disk category (2000.txt) not yet listed in SharedPreferences
        val sim1Dir = File(File(context.filesDir, StorageConstants.CARDS_ROOT_DIR), "sim1")
        sim1Dir.mkdirs()
        File(sim1Dir, "1500.txt").writeText("150099991\n150099992\n150099993\n")
        File(sim1Dir, "2000.txt").writeText("")
        val expectedCats = allCats + listOf(1500, 2000)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                QuickSendCardBottomSheet(
                    initialSim = 1,
                    onDismiss = {},
                    onDispatched = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("quick_send_categories_grid").assertExists()

        // ALL 14 categories MUST exist (none truncated at 8!), including 400, 500, 750, 1000, on-disk 1500, and empty on-disk 2000
        expectedCats.forEach { cat ->
            composeRule.onNodeWithTag("quick_send_cat_$cat").performScrollTo().assertIsDisplayed()
        }
        // Selecting the 13th category (1500) updates the selected state & stock count cleanly
        composeRule.onNodeWithTag("quick_send_cat_1500")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("المتاح: ${ye.alkamel.cardsender.ui.theme.ArabicTextFormat.number(3)} كرت")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
