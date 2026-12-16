package ye.alkamel.cardsender.ui.navigation

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import ye.alkamel.cardsender.BackgroundHelper
import ye.alkamel.cardsender.R
import ye.alkamel.cardsender.SmsArchiveActivity
import ye.alkamel.cardsender.ui.components.DelayedTransferMandatoryDialogHost
import ye.alkamel.cardsender.ui.components.PremiumScreenBackground
import ye.alkamel.cardsender.ui.components.QuickSendCardBottomSheet
import ye.alkamel.cardsender.ui.screens.AddCardsScreen
import ye.alkamel.cardsender.ui.screens.AlternateNumbersScreen
import ye.alkamel.cardsender.ui.screens.AutoWalletsScreen
import ye.alkamel.cardsender.ui.screens.BackupScreen
import ye.alkamel.cardsender.ui.screens.CategoriesScreen
import ye.alkamel.cardsender.ui.screens.SubscriberCreditsScreen
import ye.alkamel.cardsender.ui.screens.CategoryPrefixesScreen
import ye.alkamel.cardsender.ui.screens.CollectAndWinScreen
import ye.alkamel.cardsender.ui.screens.ContestScreen
import ye.alkamel.cardsender.ui.screens.CustomWalletFormatsScreen
import ye.alkamel.cardsender.ui.screens.DashboardScreen
import ye.alkamel.cardsender.ui.screens.DelayedTransfersScreen
import ye.alkamel.cardsender.ui.screens.DesignSystemPreviewScreen
import ye.alkamel.cardsender.ui.screens.InventoryScreen
import ye.alkamel.cardsender.ui.screens.LoansScreen
import ye.alkamel.cardsender.ui.screens.MessageSettingsScreen
import ye.alkamel.cardsender.ui.screens.MoveCardsScreen
import ye.alkamel.cardsender.ui.screens.NotificationsCenterScreen
import ye.alkamel.cardsender.ui.screens.OperationsScreen
import ye.alkamel.cardsender.ui.screens.SalesReportScreen
import ye.alkamel.cardsender.ui.screens.SalesScreen
import ye.alkamel.cardsender.ui.screens.ServicesHubScreen
import ye.alkamel.cardsender.ui.screens.SmsReviewScreen
import ye.alkamel.cardsender.ui.screens.StockAlertsScreen
import ye.alkamel.cardsender.ui.screens.UnavailableCardsScreen
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelMotion
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.viewmodel.DashboardViewModel

private data class PrimaryNavTab(
    val route: AppRoute,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private data class QuickSendSheetRequest(
    val sim: Int = 1,
    val preselectedCategory: Int? = null,
    val asLoan: Boolean = false
)

private val primaryTabs = listOf(
    PrimaryNavTab(
        AppRoute.Dashboard,
        R.string.nav_dashboard,
        AlKamelIcons.NavDashboardActive,
        AlKamelIcons.NavDashboardInactive,
        "nav_tab_dashboard"
    ),
    PrimaryNavTab(
        AppRoute.Inventory,
        R.string.nav_inventory,
        AlKamelIcons.NavInventoryActive,
        AlKamelIcons.NavInventoryInactive,
        "nav_tab_inventory"
    ),
    PrimaryNavTab(
        AppRoute.Sales,
        R.string.nav_sales,
        AlKamelIcons.Loans,
        AlKamelIcons.Loans,
        "nav_tab_sales"
    ),
    PrimaryNavTab(
        AppRoute.Operations,
        R.string.nav_operations,
        AlKamelIcons.NavOperationsActive,
        AlKamelIcons.NavOperationsInactive,
        "nav_tab_operations"
    ),
    PrimaryNavTab(
        AppRoute.Services,
        R.string.nav_services,
        AlKamelIcons.NavServicesActive,
        AlKamelIcons.NavServicesInactive,
        "nav_tab_services"
    )
)

@Composable
fun AlKamelNavHost(
    dashboardViewModel: DashboardViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val dashboardListState = rememberLazyListState()
    var quickSendRequest by remember { mutableStateOf<QuickSendSheetRequest?>(null) }

    val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isPrimaryTab = primaryTabs.any { tab -> currentDestination?.hasRoute(tab.route::class) == true }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        dashboardViewModel.refreshOnResume()
    }

    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    fun openDrawer() {
        coroutineScope.launch { drawerState.open() }
    }

    fun closeDrawer() {
        if (drawerState.isOpen) {
            coroutineScope.launch { drawerState.close() }
        }
    }

    fun switchToTab(route: AppRoute) {
        val liveDest = navController.currentDestination
        if (liveDest?.hasRoute(route::class) == true) {
            closeDrawer()
            return
        }
        // Navigate synchronously inside onClick before any drawer animation
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
        closeDrawer()
    }

    fun navigateSubRoute(route: AppRoute) {
        val liveDest = navController.currentDestination
        if (liveDest?.hasRoute(route::class) == true) {
            closeDrawer()
            return
        }
        navController.navigate(route) {
            launchSingleTop = true
        }
        closeDrawer()
    }

    fun openSmsArchive() {
        closeDrawer()
        context.startActivity(Intent(context, SmsArchiveActivity::class.java))
    }

    fun openBatterySettings() {
        closeDrawer()
        BackgroundHelper.openBatteryOptimizationSettings(context)
    }

    fun notifyDashboardDataChanged() {
        dashboardViewModel.refresh(force = true)
    }

    fun openQuickSend(asLoan: Boolean = false, category: Int? = null, sim: Int = 1) {
        quickSendRequest = QuickSendSheetRequest(
            sim = ye.alkamel.cardsender.SimRouting.normalizeSim(sim),
            preselectedCategory = category,
            asLoan = asLoan
        )
    }

    fun badgeCountFor(route: AppRoute): Int = when (route) {
        AppRoute.Inventory -> dashboardState.lowStockAlerts.size
        AppRoute.Operations -> dashboardState.pendingQueueCount
        else -> 0
    }

    val ext = AlKamelTheme.colors

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = isPrimaryTab,
        drawerContent = {
            AlKamelNavigationDrawerContent(
                dashboardState = dashboardState,
                isRouteSelected = { route -> currentDestination?.hasRoute(route::class) == true },
                onSelectPrimaryTab = ::switchToTab,
                onNavigateSubRoute = ::navigateSubRoute,
                onOpenSmsArchive = ::openSmsArchive,
                onOpenBatterySettings = ::openBatterySettings
            )
        }
    ) {
        PremiumScreenBackground {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 600.dp

                Scaffold(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    bottomBar = {
                        if (isPrimaryTab && !useNavigationRail) {
                            FloatingPillBottomNavBar3D(
                                tabs = primaryTabs,
                                isSelected = { tab -> currentDestination?.hasRoute(tab.route::class) == true },
                                badgeCountFor = ::badgeCountFor,
                                onSelectTab = ::switchToTab
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (isPrimaryTab && useNavigationRail) {
                            NavigationRail(
                                containerColor = ext.dockSurface,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                primaryTabs.forEach { tab ->
                                    val selected = currentDestination?.hasRoute(tab.route::class) == true
                                    val badgeCount = badgeCountFor(tab.route)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { switchToTab(tab.route) },
                                        modifier = Modifier.testTag("${tab.tag}_rail"),
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = Color.White,
                                            selectedTextColor = ext.brandOrange,
                                            indicatorColor = ext.brandOrange,
                                            unselectedIconColor = if (ext.isDark) MaterialTheme.colorScheme.onSurfaceVariant else ext.textMuted,
                                            unselectedTextColor = if (ext.isDark) MaterialTheme.colorScheme.onSurfaceVariant else ext.textMuted
                                        ),
                                        icon = {
                                            TabIconWithBadge(
                                                icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes),
                                                badgeCount = badgeCount
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(tab.labelRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            NavHost(
                                navController = navController,
                                startDestination = AppRoute.Dashboard,
                                enterTransition = { AlKamelMotion.tabEnter() },
                                exitTransition = { AlKamelMotion.tabExit() },
                                popEnterTransition = { AlKamelMotion.tabEnter() },
                                popExitTransition = { AlKamelMotion.tabExit() }
                            ) {
                                // Group 1: 5 Primary Operational Tabs (3D HTML Parity)
                                composable<AppRoute.Dashboard> {
                                    DashboardScreen(
                                        state = dashboardState,
                                        listState = dashboardListState,
                                        onOpenDrawer = ::openDrawer,
                                        onRefresh = { dashboardViewModel.refresh(force = true) },
                                        onToggleServices = dashboardViewModel::setServicesEnabled,
                                        onOpenTab = ::switchToTab,
                                        onNavigateSubRoute = ::navigateSubRoute,
                                        onOpenSmsArchive = ::openSmsArchive,
                                        onOpenBatterySettings = ::openBatterySettings,
                                        onOpenQuickSend = { asLoan ->
                                            openQuickSend(asLoan = asLoan)
                                        }
                                    )
                                }
                                composable<AppRoute.Inventory> {
                                    InventoryScreen(
                                        onOpenDrawer = ::openDrawer,
                                        onNavigateSubRoute = ::navigateSubRoute,
                                        onDataChanged = ::notifyDashboardDataChanged,
                                        dataVersion = dashboardState.dataVersion,
                                        alertBadgeCount = dashboardState.totalAlertBadgeCount,
                                        onOpenQuickSend = { category, sim ->
                                            openQuickSend(asLoan = false, category = category, sim = sim)
                                        }
                                    )
                                }
                                composable<AppRoute.Sales> {
                                    SalesScreen(
                                        onOpenDrawer = ::openDrawer,
                                        onNavigateSubRoute = ::navigateSubRoute,
                                        onDataChanged = ::notifyDashboardDataChanged,
                                        dataVersion = dashboardState.dataVersion,
                                        alertBadgeCount = dashboardState.totalAlertBadgeCount,
                                        onOpenQuickSend = { openQuickSend() }
                                    )
                                }
                                composable<AppRoute.Operations> {
                                    OperationsScreen(
                                        onOpenDrawer = ::openDrawer,
                                        onNavigateSubRoute = ::navigateSubRoute,
                                        onDataChanged = ::notifyDashboardDataChanged,
                                        dataVersion = dashboardState.dataVersion,
                                        alertBadgeCount = dashboardState.totalAlertBadgeCount,
                                        onOpenQuickSend = { asLoan -> openQuickSend(asLoan = asLoan) }
                                    )
                                }
                                composable<AppRoute.Services> {
                                    ServicesHubScreen(
                                        onOpenDrawer = ::openDrawer,
                                        onNavigateSubRoute = ::navigateSubRoute,
                                        onDataChanged = ::notifyDashboardDataChanged,
                                        dataVersion = dashboardState.dataVersion,
                                        alertBadgeCount = dashboardState.totalAlertBadgeCount,
                                        onOpenQuickSend = { openQuickSend() }
                                    )
                                }

                                // Group 3: Inventory Forms (Add, Move, Categories)
                                composable<AppRoute.AddCards>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    AddCardsScreen(
                                        onBack = { navController.popBackStack() },
                                        onOpenCategories = { navigateSubRoute(AppRoute.Categories) },
                                        onOpenMoveCards = { navigateSubRoute(AppRoute.MoveCards) },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.MoveCards>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    MoveCardsScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.Categories>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    CategoriesScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                // Group 5: Settings & Backup
                                composable<AppRoute.CategoryPrefixes>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) { CategoryPrefixesScreen(onBack = { navController.popBackStack() }) }

                                composable<AppRoute.StockAlerts>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    StockAlertsScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                // Group 4: Reports & Searchable Lists
                                composable<AppRoute.SalesReport>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) { SalesReportScreen(onBack = { navController.popBackStack() }) }

                                // Group 2: Customer Services & SMS Review
                                composable<AppRoute.SmsReview>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    SmsReviewScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.AutoWallets>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    AutoWalletsScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.Loans>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    LoansScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.SubscriberCredits>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    SubscriberCreditsScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.CollectAndWin>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    CollectAndWinScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.Contests>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    ContestScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.DelayedTransfers>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    DelayedTransfersScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.UnavailableCards>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    UnavailableCardsScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.AlternateNumbers>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    AlternateNumbersScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.MessageSettings>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) { MessageSettingsScreen(onBack = { navController.popBackStack() }) }

                                composable<AppRoute.CustomWalletFormats>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) { CustomWalletFormatsScreen(onBack = { navController.popBackStack() }) }

                                composable<AppRoute.Backup>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    BackupScreen(
                                        onBack = { navController.popBackStack() },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.Notifications>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) {
                                    NotificationsCenterScreen(
                                        onBack = { navController.popBackStack() },
                                        onNavigateTarget = { targetRoute ->
                                            if (targetRoute == AppRoute.Operations) {
                                                switchToTab(targetRoute)
                                            } else {
                                                navigateSubRoute(targetRoute)
                                            }
                                        },
                                        onDataChanged = ::notifyDashboardDataChanged
                                    )
                                }

                                composable<AppRoute.DesignSystemPreview>(
                                    enterTransition = { AlKamelMotion.pageEnter() },
                                    exitTransition = { AlKamelMotion.pageExit() },
                                    popEnterTransition = { AlKamelMotion.pagePopEnter() },
                                    popExitTransition = { AlKamelMotion.pagePopExit() }
                                ) { DesignSystemPreviewScreen(onBack = { navController.popBackStack() }) }
                            }
                        }
                    }
                }

                // Shared 3D Quick Send / Sell Card Bottom Sheet accessible from every primary screen
                quickSendRequest?.let { req ->
                    QuickSendCardBottomSheet(
                        initialSim = req.sim,
                        initialCategory = req.preselectedCategory,
                        initialAsLoan = req.asLoan,
                        onDismiss = { quickSendRequest = null },
                        onDispatched = { notifyDashboardDataChanged() }
                    )
                }

                // Mandatory blocking popup for intercepted delayed wallet notifications («الحوالات المتأخرة»)
                DelayedTransferMandatoryDialogHost(
                    onDataChanged = ::notifyDashboardDataChanged
                )
            }
        }
    }
}

/**
 * 3D Floating Pill Bottom Navigation Dock matching `.floating-pill-3d`:
 * Translucent elevated pill with crisp top specular bevel, deep drop shadow, and
 * tactile Orange-to-Crimson 3D glowing active pill displaying icon + Arabic label.
 */
@Composable
private fun FloatingPillBottomNavBar3D(
    tabs: List<PrimaryNavTab>,
    isSelected: (PrimaryNavTab) -> Boolean,
    badgeCountFor: (AppRoute) -> Int,
    onSelectTab: (AppRoute) -> Unit
) {
    val ext = AlKamelTheme.colors
    val dockShape = RoundedCornerShape(AlkamelDimens.PillCorner)
    val pillShape = RoundedCornerShape(AlkamelDimens.PillCorner)
    val bevelTop = ext.bevelTop

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("floating_pill_nav_bar")
                .shadow(
                    elevation = if (ext.isDark) 18.dp else 14.dp,
                    shape = dockShape,
                    ambientColor = ext.bevelBottom,
                    spotColor = ext.bevelBottom
                )
                .drawWithContent {
                    drawContent()
                    drawLine(
                        color = bevelTop,
                        start = Offset(24.dp.toPx(), 1.dp.toPx()),
                        end = Offset(size.width - 24.dp.toPx(), 1.dp.toPx()),
                        strokeWidth = 1.2.dp.toPx()
                    )
                },
            shape = dockShape,
            color = ext.dockSurface,
            border = BorderStroke(1.dp, if (ext.isDark) ext.cardBorder else ext.cardBorderStrong)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val selected = isSelected(tab)
                    val badgeCount = badgeCountFor(tab.route)
                    val label = stringResource(tab.labelRes)
                    val interactionSource = remember { MutableInteractionSource() }
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) Color.White else if (ext.isDark) MaterialTheme.colorScheme.onSurfaceVariant else ext.textMuted,
                        label = "navIconTint"
                    )

                    Box(
                        modifier = Modifier
                            .weight(if (selected) 1.75f else 1f)
                            .heightIn(min = 50.dp)
                            .then(
                                if (selected) {
                                    Modifier
                                        .shadow(
                                            elevation = 10.dp,
                                            shape = pillShape,
                                            ambientColor = AlkamelColors.BrandRed.copy(alpha = 0.50f),
                                            spotColor = AlkamelColors.BrandOrangeBright.copy(alpha = 0.55f)
                                        )
                                        .clip(pillShape)
                                        .background(AlkamelColors.OrangeRed3DGradient)
                                        .border(1.dp, Color.White.copy(alpha = 0.28f), pillShape)
                                        .drawWithContent {
                                            drawContent()
                                            drawLine(
                                                color = Color.White.copy(alpha = 0.42f),
                                                start = Offset(14.dp.toPx(), 1.dp.toPx()),
                                                end = Offset(size.width - 14.dp.toPx(), 1.dp.toPx()),
                                                strokeWidth = 1.2.dp.toPx()
                                            )
                                        }
                                } else {
                                    Modifier.clip(pillShape)
                                }
                            )
                            .semantics { this.selected = selected }
                            .testTag(tab.tag)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(color = if (selected) Color.White else ext.brandOrange),
                                role = Role.Tab,
                                onClick = { onSelectTab(tab.route) }
                            )
                            .padding(horizontal = if (selected) 10.dp else 4.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            TabIconWithBadge(
                                icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = label,
                                badgeCount = badgeCount,
                                tint = iconTint
                            )
                            if (selected) {
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIconWithBadge(
    icon: ImageVector,
    contentDescription: String,
    badgeCount: Int,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = AlKamelTheme.colors.brandRed,
                    contentColor = Color.White
                ) {
                    Text(if (badgeCount > 99) "99+" else badgeCount.toString())
                }
            }
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
    } else {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}
