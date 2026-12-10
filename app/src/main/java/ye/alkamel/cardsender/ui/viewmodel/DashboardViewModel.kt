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
    val servicesEnabled: Boolean = true,
    val batteryOptimizedIgnored: Boolean = false,
    val licenseText: String = "",
    val todayDateArabic: String = "",
    val totalStock: Int = 0,
    val categoriesCount: Int = 0,
    val todaySalesCount: Int = 0,
    val todaySalesValue: Int = 0,
    val totalSalesCountAll: Int = 0,
    val totalSalesValue: Int = 0,
    val last7DaysSalesAll: List<DailySalesPoint> = emptyList(),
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
    val visibleStock: Int get() = totalStock
    val visibleCategoriesCount: Int get() = categoriesCount
    val visibleTodaySalesCount: Int get() = todaySalesCount
    val visibleTodaySalesValue: Int get() = todaySalesValue
    val visibleTotalSalesValue: Int get() = totalSalesValue
    val visibleLast7DaysSales: List<DailySalesPoint> get() = last7DaysSalesAll
    val visibleLowStockAlerts: List<LowStockAlertItem> get() = lowStockAlerts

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

        val cats = CardStore.categories(ctx)
        val lowAlerts = mutableListOf<LowStockAlertItem>()
        var stockTotal = 0
        cats.forEach { amount ->
            val count = CardStore.count(ctx, amount)
            stockTotal += count
            val threshold = StockNotification.getThreshold(ctx, amount)
            if (threshold > 0 && count <= threshold) {
                lowAlerts.add(LowStockAlertItem(amount = amount, remaining = count, threshold = threshold))
            }
        }

        val allSales = CardStore.sales(ctx)
        val todaySales = allSales.filter { it.time.startsWith(todayKey) }
        val last7All = buildLast7DaysSeries(allSales)

        val queue = PendingQueue.pending(ctx)
        val reviewCount = queue.count { it.state == "REVIEW" }
        val recentOps = OperationLog.recent(ctx, limit = 3)

        val activeLoans = LoanManager.activeLoans(ctx)
        val activeLoansCount = activeLoans.size
        val activeLoansValue = activeLoans.sumOf { it.effectiveRemaining }
        val rewardEnabled = RewardManager.isEnabled(ctx)
        val rewardRules = RewardManager.rules(ctx).count { it.enabled }
        val unavailableEnabled = UnavailableCardManager.isEnabled(ctx)
        val mappedCount = ContactMap.all(ctx).size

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
            totalStock = stockTotal,
            categoriesCount = cats.size,
            todaySalesCount = todaySales.size,
            todaySalesValue = todaySales.sumOf { it.amount },
            totalSalesCountAll = allSales.size,
            totalSalesValue = allSales.sumOf { it.amount },
            last7DaysSalesAll = last7All,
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
