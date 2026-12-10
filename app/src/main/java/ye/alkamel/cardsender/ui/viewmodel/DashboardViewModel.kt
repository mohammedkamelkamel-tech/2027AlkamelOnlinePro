package ye.alkamel.cardsender.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.AppNotificationCenter
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.BackgroundHelper
import ye.alkamel.cardsender.CardQueueProcessor
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.ContactMap
import ye.alkamel.cardsender.licensing.OfflineLicenseManager
import ye.alkamel.cardsender.LoanManager
import ye.alkamel.cardsender.Operation
import ye.alkamel.cardsender.OperationLog
import ye.alkamel.cardsender.PendingQueue
import ye.alkamel.cardsender.RewardManager
import ye.alkamel.cardsender.Sale
import ye.alkamel.cardsender.ServiceControl
import ye.alkamel.cardsender.StockNotification
import ye.alkamel.cardsender.SubscriberCreditManager
import ye.alkamel.cardsender.UnavailableCardManager
import ye.alkamel.cardsender.ui.components.DailySalesPoint
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class LowStockAlertItem(
    val sim: Int,
    val amount: Int,
    val remaining: Int,
    val threshold: Int
)

data class DashboardWalletSummary(
    val id: Long,
    val name: String,
    val senderAddress: String,
    val enabled: Boolean,
    val balance: Double,
    val subscribersCount: Int
)

data class DashboardUiState(
    val isLoading: Boolean = true,
    val selectedSim: Int = 0, // 0 = All, 1 = SIM 1, 2 = SIM 2
    val servicesEnabled: Boolean = true,
    val batteryOptimizedIgnored: Boolean = false,
    val licenseText: String = "",
    val todayDateArabic: String = "",
    val stockSim1: Int = 0,
    val stockSim2: Int = 0,
    val categoriesCountSim1: Int = 0,
    val categoriesCountSim2: Int = 0,
    val todaySalesCountSim1: Int = 0,
    val todaySalesCountSim2: Int = 0,
    val todaySalesValueSim1: Int = 0,
    val todaySalesValueSim2: Int = 0,
    val totalSalesCountAll: Int = 0,
    val totalSalesValueSim1: Int = 0,
    val totalSalesValueSim2: Int = 0,
    val last7DaysSalesAll: List<DailySalesPoint> = emptyList(),
    val last7DaysSalesSim1: List<DailySalesPoint> = emptyList(),
    val last7DaysSalesSim2: List<DailySalesPoint> = emptyList(),
    val pendingQueueCount: Int = 0,
    val reviewQueueCount: Int = 0,
    val activeLoansCount: Int = 0,
    val activeLoansValue: Int = 0,
    val rewardEnabled: Boolean = false,
    val rewardRulesCount: Int = 0,
    val unavailableEnabled: Boolean = false,
    val mappedContactsCount: Int = 0,
    val walletSubscribersCount: Int = 0,
    val activeWalletsCount: Int = 0,
    val totalWalletsCount: Int = 0,
    val totalWalletBalance: Double = 0.0,
    val wallets: List<DashboardWalletSummary> = emptyList(),
    val lowStockAlerts: List<LowStockAlertItem> = emptyList(),
    val unreadNotificationsCount: Int = 0,
    val recentOperations: List<Operation> = emptyList(),
    val lastUpdatedLabel: String = "",
    val dataVersion: Int = 0
) {
    val visibleStock: Int
        get() = when (selectedSim) {
            1 -> stockSim1
            2 -> stockSim2
            else -> stockSim1 + stockSim2
        }

    val visibleCategoriesCount: Int
        get() = when (selectedSim) {
            1 -> categoriesCountSim1
            2 -> categoriesCountSim2
            else -> categoriesCountSim1 + categoriesCountSim2
        }

    val visibleTodaySalesCount: Int
        get() = when (selectedSim) {
            1 -> todaySalesCountSim1
            2 -> todaySalesCountSim2
            else -> todaySalesCountSim1 + todaySalesCountSim2
        }

    val visibleTodaySalesValue: Int
        get() = when (selectedSim) {
            1 -> todaySalesValueSim1
            2 -> todaySalesValueSim2
            else -> todaySalesValueSim1 + todaySalesValueSim2
        }

    val visibleTotalSalesValue: Int
        get() = when (selectedSim) {
            1 -> totalSalesValueSim1
            2 -> totalSalesValueSim2
            else -> totalSalesValueSim1 + totalSalesValueSim2
        }

    val visibleLast7DaysSales: List<DailySalesPoint>
        get() = when (selectedSim) {
            1 -> last7DaysSalesSim1
            2 -> last7DaysSalesSim2
            else -> last7DaysSalesAll
        }

    val visibleLowStockAlerts: List<LowStockAlertItem>
        get() = if (selectedSim == 0) lowStockAlerts else lowStockAlerts.filter { it.sim == selectedSim }

    val totalSubscribersCount: Int
        get() = walletSubscribersCount + mappedContactsCount

    val totalAlertBadgeCount: Int
        get() = unreadNotificationsCount
}

/**
 * Activity/NavHost-scoped DashboardViewModel that loads 100% real data off the main thread
 * and preserves UI state across tab switches and sub-screen returns without unnecessary reloads.
 */
class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private var hasLoadedOnce = false
    private var lastLoadedAtMs = 0L
    private var refreshJob: kotlinx.coroutines.Job? = null

    init {
        refresh(force = true)
        viewModelScope.launch {
            merge(
                LoanManager.changes.drop(1),
                SubscriberCreditManager.changes.drop(1)
            ).collect {
                refresh(force = true)
            }
        }
    }

    fun selectSim(sim: Int) {
        if (sim !in 0..2) return
        _uiState.update { it.copy(selectedSim = sim) }
    }

    fun refreshIfNeeded() {
        if (!hasLoadedOnce) {
            refresh(force = true)
        }
    }

    fun refreshOnResume() {
        val now = System.currentTimeMillis()
        if (hasLoadedOnce && (now - lastLoadedAtMs) < 400L) return
        refresh(force = true)
    }

    fun refresh(force: Boolean = true) {
        if (!force && hasLoadedOnce) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = !hasLoadedOnce) }
            val snapshot = withContext(Dispatchers.IO) { loadSnapshot() }
            hasLoadedOnce = true
            lastLoadedAtMs = System.currentTimeMillis()
            _uiState.update { current ->
                snapshot.copy(
                    selectedSim = current.selectedSim,
                    isLoading = false,
                    dataVersion = current.dataVersion + 1
                )
            }
        }
    }

    fun setServicesEnabled(enabled: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            ServiceControl.setEnabled(ctx, enabled)
            if (enabled) {
                CardQueueProcessor.process(ctx)
            }
            val updated = loadSnapshot()
            _uiState.update { current ->
                updated.copy(
                    selectedSim = current.selectedSim,
                    isLoading = false,
                    dataVersion = current.dataVersion + 1
                )
            }
        }
    }

    private fun loadSnapshot(): DashboardUiState {
        val ctx = getApplication<Application>()
        val now = Date()
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        val timeLabel = SimpleDateFormat("HH:mm", Locale.US).format(now)
        val arabicDate = SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar")).format(now)

        val cats1 = CardStore.categories(ctx, 1)
        val cats2 = CardStore.categories(ctx, 2)

        val lowAlerts = mutableListOf<LowStockAlertItem>()
        var stock1 = 0
        cats1.forEach { amount ->
            val count = CardStore.count(ctx, amount, 1)
            stock1 += count
            val threshold = StockNotification.getThreshold(ctx, amount, 1)
            if (threshold > 0 && count <= threshold) {
                lowAlerts.add(LowStockAlertItem(sim = 1, amount = amount, remaining = count, threshold = threshold))
            }
        }

        var stock2 = 0
        cats2.forEach { amount ->
            val count = CardStore.count(ctx, amount, 2)
            stock2 += count
            val threshold = StockNotification.getThreshold(ctx, amount, 2)
            if (threshold > 0 && count <= threshold) {
                lowAlerts.add(LowStockAlertItem(sim = 2, amount = amount, remaining = count, threshold = threshold))
            }
        }

        val allSales = CardStore.sales(ctx)
        val salesSim1 = allSales.filter { it.sim != 2 }
        val salesSim2 = allSales.filter { it.sim == 2 }
        val todaySales1 = salesSim1.filter { it.time.startsWith(todayKey) }
        val todaySales2 = salesSim2.filter { it.time.startsWith(todayKey) }

        val last7All = buildLast7DaysSeries(allSales)
        val last7Sim1 = buildLast7DaysSeries(salesSim1)
        val last7Sim2 = buildLast7DaysSeries(salesSim2)

        val queue = PendingQueue.pending(ctx)
        val reviewCount = queue.count { it.state == "REVIEW" }
        val recentOps = OperationLog.recent(ctx, limit = 3)

        val activeLoans = LoanManager.activeLoans(ctx)
        val activeLoansCount = activeLoans.size
        val activeLoansValue = activeLoans.sumOf { it.effectiveRemaining }
        val rewardEnabled = RewardManager.isEnabled(ctx)
        val rewardRules = RewardManager.rules(ctx).count { it.enabled }
        val unavailableEnabled = UnavailableCardManager.isEnabled(ctx)
        val mappedCount = ContactMap.all(ctx, 1).size + ContactMap.all(ctx, 2).size

        var walletSubscribers = 0
        var activeWallets = 0
        var totalWallets = 0
        var walletBalanceSum = 0.0
        val walletSummaries = mutableListOf<DashboardWalletSummary>()
        runCatching {
            AutoWalletDb(ctx).use { db ->
                val wallets = db.getAllWallets()
                val balances = db.getLatestBalancesByWallet()
                totalWallets = wallets.size
                activeWallets = wallets.count { it.enabled }
                walletSubscribers = db.getTotalSubscribersCount()
                walletBalanceSum = balances.values.sum()
                wallets.forEach { w ->
                    walletSummaries.add(
                        DashboardWalletSummary(
                            id = w.id,
                            name = w.name,
                            senderAddress = w.senderAddress,
                            enabled = w.enabled,
                            balance = balances[w.id] ?: 0.0,
                            subscribersCount = db.getSubscribers(w.id).size
                        )
                    )
                }
            }
        }

        val unreadNotifs = runCatching { AppNotificationCenter.unreadCount(ctx) }.getOrDefault(lowAlerts.size + reviewCount)

        return DashboardUiState(
            isLoading = false,
            servicesEnabled = ServiceControl.isEnabled(ctx),
            batteryOptimizedIgnored = BackgroundHelper.isIgnoringBatteryOptimizations(ctx),
            licenseText = OfflineLicenseManager.statusSummary(ctx),
            todayDateArabic = arabicDate,
            stockSim1 = stock1,
            stockSim2 = stock2,
            categoriesCountSim1 = cats1.size,
            categoriesCountSim2 = cats2.size,
            todaySalesCountSim1 = todaySales1.size,
            todaySalesCountSim2 = todaySales2.size,
            todaySalesValueSim1 = todaySales1.sumOf { it.amount },
            todaySalesValueSim2 = todaySales2.sumOf { it.amount },
            totalSalesCountAll = allSales.size,
            totalSalesValueSim1 = salesSim1.sumOf { it.amount },
            totalSalesValueSim2 = salesSim2.sumOf { it.amount },
            last7DaysSalesAll = last7All,
            last7DaysSalesSim1 = last7Sim1,
            last7DaysSalesSim2 = last7Sim2,
            pendingQueueCount = queue.size,
            reviewQueueCount = reviewCount,
            activeLoansCount = activeLoansCount,
            activeLoansValue = activeLoansValue,
            rewardEnabled = rewardEnabled,
            rewardRulesCount = rewardRules,
            unavailableEnabled = unavailableEnabled,
            mappedContactsCount = mappedCount,
            walletSubscribersCount = walletSubscribers,
            activeWalletsCount = activeWallets,
            totalWalletsCount = totalWallets,
            totalWalletBalance = walletBalanceSum,
            wallets = walletSummaries,
            lowStockAlerts = lowAlerts,
            unreadNotificationsCount = unreadNotifs,
            recentOperations = recentOps,
            lastUpdatedLabel = timeLabel
        )
    }

    companion object {
        fun buildLast7DaysSeries(sales: List<Sale>): List<DailySalesPoint> {
            val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val shortDayNames = arrayOf("", "أحد", "إثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت")
            val byDate = sales.groupBy { it.time.take(10) }
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -6)
            return (0 until 7).map {
                val key = keyFmt.format(cal.time)
                val dow = cal.get(Calendar.DAY_OF_WEEK)
                val dayLabel = shortDayNames.getOrElse(dow) { "" }
                val daySales = byDate[key].orEmpty()
                cal.add(Calendar.DAY_OF_YEAR, 1)
                DailySalesPoint(
                    dateKey = key,
                    dayLabel = dayLabel,
                    totalValue = daySales.sumOf { s -> s.amount },
                    salesCount = daySales.size
                )
            }
        }
    }
}
