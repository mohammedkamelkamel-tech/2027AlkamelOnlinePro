package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.screens.DashboardScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.viewmodel.DashboardUiState
import ye.alkamel.cardsender.ui.viewmodel.DashboardViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Verifies the Premium Edition analytics, real 7-day sales chart aggregation,
 * read-only wallet latest-balance aggregation, and Premium Dashboard rendering.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class PremiumRedesignAnalyticsRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("alkamel_auto_wallets.db")
    }

    @Test
    fun `buildLast7DaysSeries returns 7 real zero points when sales are empty`() {
        val series = DashboardViewModel.buildLast7DaysSeries(emptyList())
        assertEquals(7, series.size)
        assertTrue(series.all { it.totalValue == 0 && it.salesCount == 0 && it.dayLabel.isNotBlank() })
    }

    @Test
    fun `buildLast7DaysSeries aggregates real sales across today and earlier days accurately`() {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayCal = Calendar.getInstance()
        val todayKey = fmt.format(todayCal.time)

        val twoDaysAgoCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -2) }
        val twoDaysAgoKey = fmt.format(twoDaysAgoCal.time)

        val tenDaysAgoCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -10) }
        val tenDaysAgoKey = fmt.format(tenDaysAgoCal.time)

        val sales = listOf(
            Sale(time = "$todayKey 09:10:00", amount = 100, phone = "771000001", card = "100111", sim = 1),
            Sale(time = "$todayKey 14:30:00", amount = 250, phone = "771000002", card = "250222", sim = 2),
            Sale(time = "$twoDaysAgoKey 11:00:00", amount = 500, phone = "771000003", card = "500333", sim = 1),
            Sale(time = "$tenDaysAgoKey 08:00:00", amount = 999, phone = "771000004", card = "999444", sim = 1)
        )

        val series = DashboardViewModel.buildLast7DaysSeries(sales)
        assertEquals(7, series.size)

        val todayPoint = series.last()
        assertEquals(todayKey, todayPoint.dateKey)
        assertEquals(350, todayPoint.totalValue)
        assertEquals(2, todayPoint.salesCount)

        val twoDaysAgoPoint = series.first { it.dateKey == twoDaysAgoKey }
        assertEquals(500, twoDaysAgoPoint.totalValue)
        assertEquals(1, twoDaysAgoPoint.salesCount)

        // 10-day-old sale must NOT appear inside the 7-day window
        assertEquals(850, series.sumOf { it.totalValue })
        assertEquals(3, series.sumOf { it.salesCount })
    }

    @Test
    fun `getLatestBalancesByWallet returns only newest parsed balance per wallet`() {
        AutoWalletDb(context).use { db ->
            val wallet1 = db.insertWallet(
                name = "ون كاش",
                senderAddress = "OneCash",
                sampleMessage = "استلمت 100.00\nمن محمد كامل\nرصيدك 1,191.64 ر.ي"
            )
            val wallet2 = db.insertWallet(
                name = "جوال موني",
                senderAddress = "Jawali",
                sampleMessage = "استلمت 200.00\nمن علي سالم\nرصيدك 500.00 ر.ي"
            )

            // Older operation on wallet 1 (should be superseded by newer timestamp)
            db.claimAndRecordNonSendingOperation(
                walletId = wallet1,
                transferUid = "tx_w1_old",
                op = WalletOperation(
                    id = 0L,
                    operationUid = "op_w1_old",
                    transferUid = "tx_w1_old",
                    walletId = wallet1,
                    walletName = "ون كاش",
                    subscriberName = "محمد كامل",
                    subscriberPhone = "771111111",
                    transferAmount = 100.0,
                    cardCategory = 100,
                    cardNumber = "100001",
                    remainingBalance = "900.00",
                    senderAddress = "OneCash",
                    rawMessage = "raw1",
                    sim = 1,
                    status = WalletOperationStatus.SUCCESS,
                    failureReason = "",
                    timestamp = 1_000L
                )
            )
            // Newer operation on wallet 1 with comma formatting
            db.claimAndRecordNonSendingOperation(
                walletId = wallet1,
                transferUid = "tx_w1_new",
                op = WalletOperation(
                    id = 0L,
                    operationUid = "op_w1_new",
                    transferUid = "tx_w1_new",
                    walletId = wallet1,
                    walletName = "ون كاش",
                    subscriberName = "محمد كامل",
                    subscriberPhone = "771111111",
                    transferAmount = 200.0,
                    cardCategory = 200,
                    cardNumber = "200002",
                    remainingBalance = "1,191.64",
                    senderAddress = "OneCash",
                    rawMessage = "raw2",
                    sim = 1,
                    status = WalletOperationStatus.SUCCESS,
                    failureReason = "",
                    timestamp = 2_000L
                )
            )
            // Even newer operation on wallet 1 with blank balance (must be skipped)
            db.claimAndRecordNonSendingOperation(
                walletId = wallet1,
                transferUid = "tx_w1_blank",
                op = WalletOperation(
                    id = 0L,
                    operationUid = "op_w1_blank",
                    transferUid = "tx_w1_blank",
                    walletId = wallet1,
                    walletName = "ون كاش",
                    subscriberName = "محمد كامل",
                    subscriberPhone = "771111111",
                    transferAmount = 100.0,
                    cardCategory = 100,
                    cardNumber = "",
                    remainingBalance = "",
                    senderAddress = "OneCash",
                    rawMessage = "raw3",
                    sim = 1,
                    status = WalletOperationStatus.NO_CARD_FOUND,
                    failureReason = "لا يوجد كرت",
                    timestamp = 3_000L
                )
            )
            // Wallet 2 with Arabic-Indic digits
            db.claimAndRecordNonSendingOperation(
                walletId = wallet2,
                transferUid = "tx_w2_arabic",
                op = WalletOperation(
                    id = 0L,
                    operationUid = "op_w2_arabic",
                    transferUid = "tx_w2_arabic",
                    walletId = wallet2,
                    walletName = "جوال موني",
                    subscriberName = "علي سالم",
                    subscriberPhone = "772222222",
                    transferAmount = 250.0,
                    cardCategory = 250,
                    cardNumber = "250003",
                    remainingBalance = "١٢٥٠.٥٠",
                    senderAddress = "Jawali",
                    rawMessage = "raw4",
                    sim = 1,
                    status = WalletOperationStatus.SUCCESS,
                    failureReason = "",
                    timestamp = 2_500L
                )
            )

            val balances = db.getLatestBalancesByWallet()
            assertEquals(2, balances.size)
            assertEquals(1191.64, balances[wallet1] ?: -1.0, 0.001)
            assertEquals(1250.50, balances[wallet2] ?: -1.0, 0.001)
            assertEquals(2442.14, balances.values.sum(), 0.001)
        }
    }

    @Test
    fun `premium dashboard renders all 6 jewelled KPI cards and real 7-day sales chart`() {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayKey = fmt.format(Calendar.getInstance().time)
        val sampleSales = listOf(
            Sale(time = "$todayKey 10:00:00", amount = 250, phone = "771234567", card = "250991", sim = 1),
            Sale(time = "$todayKey 12:00:00", amount = 100, phone = "771234568", card = "100992", sim = 1)
        )
        val series = DashboardViewModel.buildLast7DaysSeries(sampleSales)
        val state = DashboardUiState(
            isLoading = false,
            servicesEnabled = true,
            todayDateArabic = "الأحد، 29 نوفمبر 2026",
            stockSim1 = 42,
            categoriesCountSim1 = 4,
            todaySalesCountSim1 = 2,
            todaySalesValueSim1 = 350,
            totalSalesCountAll = 2,
            totalSalesValueSim1 = 350,
            last7DaysSalesAll = series,
            last7DaysSalesSim1 = series,
            activeLoansCount = 1,
            activeLoansValue = 100,
            walletSubscribersCount = 5,
            activeWalletsCount = 2,
            totalWalletsCount = 2,
            totalWalletBalance = 1191.64
        )

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                DashboardScreen(
                    state = state,
                    listState = rememberLazyListState(),
                    onOpenDrawer = {},
                    onRefresh = {},
                    onSelectSim = {},
                    onToggleServices = {},
                    onOpenTab = {},
                    onNavigateSubRoute = {},
                    onOpenSmsArchive = {},
                    onOpenBatterySettings = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("kpi_sales_card").assertIsDisplayed()
        composeRule.onNodeWithTag("kpi_inventory_card").assertIsDisplayed()
        composeRule.onNodeWithTag("kpi_wallets_card").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("kpi_collection_card"))
        composeRule.onNodeWithTag("kpi_loans_card").assertIsDisplayed()
        composeRule.onNodeWithTag("kpi_collection_card").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("kpi_queue_card"))
        composeRule.onNodeWithTag("kpi_queue_card").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("dashboard_sales_chart"))
        composeRule.onNodeWithTag("dashboard_sales_chart").assertIsDisplayed()
    }

    @Test
    fun `theme preference defaults to dark mode and persists dark to light switching`() {
        context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
            .edit().remove("ui_dark_mode_enabled").commit()

        assertTrue(ye.alkamel.cardsender.ui.theme.ThemePreference.isDarkMode(context))

        ye.alkamel.cardsender.ui.theme.ThemePreference.setDarkMode(context, false)
        assertEquals(false, ye.alkamel.cardsender.ui.theme.ThemePreference.isDarkMode(context))

        ye.alkamel.cardsender.ui.theme.ThemePreference.setDarkMode(context, true)
        assertEquals(true, ye.alkamel.cardsender.ui.theme.ThemePreference.isDarkMode(context))
    }

    @Test
    fun `tri-color 3D wallet accent maps OneCash Orange, Jawali Blue, and Jaib Crimson`() {
        assertEquals(
            ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandOrangeBright,
            ye.alkamel.cardsender.ui.theme.AlkamelColors.walletAccent("ون كاش")
        )
        assertEquals(
            ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandBlueBright,
            ye.alkamel.cardsender.ui.theme.AlkamelColors.walletAccent("جوالي")
        )
        assertEquals(
            ye.alkamel.cardsender.ui.theme.AlkamelColors.BrandRed,
            ye.alkamel.cardsender.ui.theme.AlkamelColors.walletAccent("جيب")
        )
    }

    @Test
    fun `quick card dispatcher prevents duplicates and never deletes card before SMS confirmation`() {
        // Seed 2 real cards in SIM 1 category 100
        CardStore.addCategory(context, 100, 1)
        CardStore.addCards(context, 100, "1009990001\n1009990002", 1)
        val initialCount = CardStore.count(context, 100, 1)
        assertTrue(initialCount >= 2)

        val fixedNow = 1_760_000_000_000L
        val first = ye.alkamel.cardsender.ui.components.QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "771234567",
            amount = 100,
            sim = 1,
            nowMillis = fixedNow,
            autoProcess = false
        )
        assertTrue(first.success)

        // Stock must remain completely untouched until SmsSentReceiver confirms RESULT_OK
        assertEquals(initialCount, CardStore.count(context, 100, 1))

        // Second tap within dedup window must be rejected as duplicate
        val second = ye.alkamel.cardsender.ui.components.QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "771234567",
            amount = 100,
            sim = 1,
            nowMillis = fixedNow + 2_000L,
            autoProcess = false
        )
        assertEquals(false, second.success)
        assertTrue(second.duplicateBlocked)
        assertEquals(initialCount, CardStore.count(context, 100, 1))
    }

    @Test
    fun `dashboard renders real 3D Bento wallet cards and switches dark and light modes cleanly`() {
        var darkState = true
        val state = DashboardUiState(
            isLoading = false,
            servicesEnabled = true,
            todayDateArabic = "الأحد، 29 نوفمبر 2026",
            stockSim1 = 15,
            totalWalletsCount = 3,
            activeWalletsCount = 2,
            totalWalletBalance = 2442.14,
            wallets = listOf(
                ye.alkamel.cardsender.ui.viewmodel.DashboardWalletSummary(
                    id = 1L,
                    name = "ون كاش",
                    senderAddress = "OneCash",
                    enabled = true,
                    balance = 1191.64,
                    subscribersCount = 3
                ),
                ye.alkamel.cardsender.ui.viewmodel.DashboardWalletSummary(
                    id = 2L,
                    name = "جوالي",
                    senderAddress = "Jawali",
                    enabled = true,
                    balance = 1250.50,
                    subscribersCount = 4
                ),
                ye.alkamel.cardsender.ui.viewmodel.DashboardWalletSummary(
                    id = 3L,
                    name = "جيب",
                    senderAddress = "Jaib",
                    enabled = false,
                    balance = 0.0,
                    subscribersCount = 1
                )
            )
        )

        composeRule.setContent {
            val isDark = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
            ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme(
                darkTheme = isDark.value,
                onToggleTheme = {
                    isDark.value = it
                    darkState = it
                }
            ) {
                DashboardScreen(
                    state = state,
                    listState = rememberLazyListState(),
                    onOpenDrawer = {},
                    onRefresh = {},
                    onSelectSim = {},
                    onToggleServices = {},
                    onOpenTab = {},
                    onNavigateSubRoute = {},
                    onOpenSmsArchive = {},
                    onOpenBatterySettings = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Toggle Dark -> Light directly via branded 3D header button
        composeRule.onNodeWithTag("dashboard_theme_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_theme_toggle_button").performClick()
        composeRule.waitForIdle()
        assertEquals(false, darkState)

        // Quick Send button present in branded 3D header
        composeRule.onNodeWithTag("header_quick_send_button").assertIsDisplayed()

        // Scroll vertical dashboard list to the horizontal 3D Bento wallets row and confirm wallet card visible
        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("dashboard_wallets_row"))
        composeRule.onNodeWithTag("dashboard_wallet_card_1").assertIsDisplayed()
    }
}
