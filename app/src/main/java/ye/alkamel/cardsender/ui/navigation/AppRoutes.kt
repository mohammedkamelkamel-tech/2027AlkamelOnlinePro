package ye.alkamel.cardsender.ui.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose route definitions for «الكامل-مبيعات».
 */
sealed interface AppRoute {
    // 5 Primary Bottom Navigation Tabs
    @Serializable data object Dashboard : AppRoute
    @Serializable data object Inventory : AppRoute
    @Serializable data object Sales : AppRoute
    @Serializable data object Operations : AppRoute
    @Serializable data object Services : AppRoute

    // Inventory Sub-screens
    @Serializable data object AddCards : AppRoute
    @Serializable data object MoveCards : AppRoute
    @Serializable data object Categories : AppRoute
    @Serializable data object CategoryPrefixes : AppRoute
    @Serializable data object StockAlerts : AppRoute

    // Sales Sub-screens
    @Serializable data object SalesReport : AppRoute

    // Operations Sub-screens
    @Serializable data object SmsReview : AppRoute

    // Customer Services & System Settings Sub-screens
    @Serializable data object AutoWallets : AppRoute
    @Serializable data object Loans : AppRoute
    @Serializable data object SubscriberCredits : AppRoute
    @Serializable data object CollectAndWin : AppRoute
    @Serializable data object Contests : AppRoute
    @Serializable data object DelayedTransfers : AppRoute
    @Serializable data object UnavailableCards : AppRoute
    @Serializable data object AlternateNumbers : AppRoute
    @Serializable data object MessageSettings : AppRoute
    @Serializable data object CustomWalletFormats : AppRoute
    @Serializable data object Backup : AppRoute
    @Serializable data object Notifications : AppRoute
    @Serializable data object DesignSystemPreview : AppRoute
}
