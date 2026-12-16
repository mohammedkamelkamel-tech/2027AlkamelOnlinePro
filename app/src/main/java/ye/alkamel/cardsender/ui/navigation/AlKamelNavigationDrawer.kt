package ye.alkamel.cardsender.ui.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ye.alkamel.cardsender.BuildConfig
import ye.alkamel.cardsender.DelayedTransferManager
import ye.alkamel.cardsender.R
import ye.alkamel.cardsender.SubscriberCreditManager
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.ThemeModeSegmentedToggle
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.viewmodel.DashboardUiState

@Composable
fun AlKamelNavigationDrawerContent(
    dashboardState: DashboardUiState,
    isRouteSelected: (AppRoute) -> Boolean,
    onSelectPrimaryTab: (AppRoute) -> Unit,
    onNavigateSubRoute: (AppRoute) -> Unit,
    onOpenSmsArchive: () -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val context = LocalContext.current
    val delayedVersion by DelayedTransferManager.changes.collectAsStateWithLifecycle()
    val delayedPendingCount = remember(delayedVersion) { DelayedTransferManager.pendingAlertsCount(context) }
    val creditVersion by SubscriberCreditManager.changes.collectAsStateWithLifecycle()
    val subscriberCreditsCount = remember(creditVersion) { SubscriberCreditManager.allPositive(context).size }

    ModalDrawerSheet(
        modifier = Modifier.widthIn(min = 285.dp, max = 324.dp),
        drawerContainerColor = ext.dockSurface,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        drawerShape = RoundedCornerShape(
            topEnd = AlkamelDimens.CardCornerLarge,
            bottomEnd = AlkamelDimens.CardCornerLarge
        )
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
        ) {
            // Tri-Color 3D Executive Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AlkamelColors.ExecutiveHeroGradient)
                    .statusBarsPadding()
                    .padding(horizontal = AlKamelSpacing.lg, vertical = AlKamelSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = AlkamelColors.DarkBackground.copy(alpha = 0.55f),
                            border = BorderStroke(2.dp, AlkamelColors.TriColorGradient),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = AlKamelIcons.Sales,
                                    contentDescription = null,
                                    tint = AlkamelColors.BrandOrangeBright,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                            Text(
                                text = "Alkamel Online Pro",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                        }
                    }
                    AlKamelBadge(
                        label = "v${BuildConfig.VERSION_NAME}",
                        tone = BadgeTone.GOLD,
                        showDot = false
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = dashboardState.licenseText.ifBlank { stringResource(R.string.app_subtitle) },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                AlKamelBadge(
                    label = if (dashboardState.servicesEnabled) "الإرسال التلقائي نشط" else "وضع الصيانة متوقف",
                    tone = if (dashboardState.servicesEnabled) BadgeTone.SUCCESS else BadgeTone.DANGER
                )
            }

            // Quick Dark / Light Theme Switcher inside Drawer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AlKamelSpacing.md, vertical = AlKamelSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "مظهر التطبيق",
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.textMuted
                )
                ThemeModeSegmentedToggle(
                    modifier = Modifier.fillMaxWidth(),
                    tag = "drawer_theme_toggle"
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = AlKamelSpacing.md),
                color = ext.cardBorder
            )
            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
            DrawerGroupLabel("الأقسام الرئيسية")

            DrawerItem(
                label = stringResource(R.string.nav_dashboard),
                icon = AlKamelIcons.NavDashboardActive,
                selected = isRouteSelected(AppRoute.Dashboard),
                tag = "drawer_dashboard",
                onClick = { onSelectPrimaryTab(AppRoute.Dashboard) }
            )
            DrawerItem(
                label = stringResource(R.string.nav_inventory),
                icon = AlKamelIcons.NavInventoryActive,
                selected = isRouteSelected(AppRoute.Inventory),
                badgeText = dashboardState.lowStockAlerts.size.takeIf { it > 0 }?.toString(),
                badgeTone = BadgeTone.WARNING,
                tag = "drawer_inventory",
                onClick = { onSelectPrimaryTab(AppRoute.Inventory) }
            )
            DrawerItem(
                label = stringResource(R.string.nav_sales),
                icon = AlKamelIcons.NavSalesActive,
                selected = isRouteSelected(AppRoute.Sales),
                tag = "drawer_sales",
                onClick = { onSelectPrimaryTab(AppRoute.Sales) }
            )
            DrawerItem(
                label = stringResource(R.string.nav_operations),
                icon = AlKamelIcons.NavOperationsActive,
                selected = isRouteSelected(AppRoute.Operations),
                badgeText = dashboardState.pendingQueueCount.takeIf { it > 0 }?.toString(),
                badgeTone = if (dashboardState.reviewQueueCount > 0) BadgeTone.DANGER else BadgeTone.WARNING,
                tag = "drawer_operations",
                onClick = { onSelectPrimaryTab(AppRoute.Operations) }
            )
            DrawerItem(
                label = stringResource(R.string.nav_services),
                icon = AlKamelIcons.NavServicesActive,
                selected = isRouteSelected(AppRoute.Services),
                tag = "drawer_services",
                onClick = { onSelectPrimaryTab(AppRoute.Services) }
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = AlKamelSpacing.md, vertical = AlKamelSpacing.xs),
                color = ext.cardBorder
            )
            DrawerGroupLabel("وصول سريع للخدمات والأدوات")

            DrawerItem(
                label = "إدارة المحافظ والتحويلات التلقائية",
                icon = AlKamelIcons.Loans,
                selected = isRouteSelected(AppRoute.AutoWallets),
                badgeText = dashboardState.activeWalletsCount.takeIf { it > 0 }?.toString(),
                badgeTone = BadgeTone.GOLD,
                tag = "drawer_auto_wallets",
                onClick = { onNavigateSubRoute(AppRoute.AutoWallets) }
            )
            DrawerItem(
                label = "إضافة كروت للمخزون",
                icon = AlKamelIcons.AddCard,
                selected = isRouteSelected(AppRoute.AddCards),
                tag = "drawer_add_cards",
                onClick = { onNavigateSubRoute(AppRoute.AddCards) }
            )
            DrawerItem(
                label = "التقارير والإحصائيات",
                icon = AlKamelIcons.SalesReport,
                selected = isRouteSelected(AppRoute.SalesReport),
                tag = "drawer_sales_report",
                onClick = { onNavigateSubRoute(AppRoute.SalesReport) }
            )
            DrawerItem(
                label = "سلفني والمتسلفون",
                icon = AlKamelIcons.Collection,
                selected = isRouteSelected(AppRoute.Loans),
                badgeText = dashboardState.activeLoansCount.takeIf { it > 0 }?.toString(),
                badgeTone = BadgeTone.INFO,
                tag = "drawer_loans",
                onClick = { onNavigateSubRoute(AppRoute.Loans) }
            )
            DrawerItem(
                label = "رصيد المشتركين",
                icon = AlKamelIcons.Subscribers,
                selected = isRouteSelected(AppRoute.SubscriberCredits),
                badgeText = subscriberCreditsCount.takeIf { it > 0 }?.toString(),
                badgeTone = BadgeTone.SUCCESS,
                tag = "drawer_subscriber_credits",
                onClick = { onNavigateSubRoute(AppRoute.SubscriberCredits) }
            )
            DrawerItem(
                label = "اجمع واربح",
                icon = AlKamelIcons.Rewards,
                selected = isRouteSelected(AppRoute.CollectAndWin),
                tag = "drawer_rewards",
                onClick = { onNavigateSubRoute(AppRoute.CollectAndWin) }
            )
            DrawerItem(
                label = "المسابقة والجوائز",
                icon = AlKamelIcons.Contest,
                selected = isRouteSelected(AppRoute.Contests),
                tag = "drawer_contests",
                onClick = { onNavigateSubRoute(AppRoute.Contests) }
            )
            DrawerItem(
                label = "الحوالات المتأخرة",
                icon = AlKamelIcons.Warning,
                selected = isRouteSelected(AppRoute.DelayedTransfers),
                badgeText = delayedPendingCount.takeIf { it > 0 }?.toString(),
                badgeTone = BadgeTone.DANGER,
                tag = "drawer_delayed_transfers",
                onClick = { onNavigateSubRoute(AppRoute.DelayedTransfers) }
            )
            DrawerItem(
                label = "الكروت غير المتوفرة",
                icon = AlKamelIcons.Unavailable,
                selected = isRouteSelected(AppRoute.UnavailableCards),
                tag = "drawer_unavailable",
                onClick = { onNavigateSubRoute(AppRoute.UnavailableCards) }
            )
            DrawerItem(
                label = "ربط الأرقام البديلة",
                icon = AlKamelIcons.AlternateNumbers,
                selected = isRouteSelected(AppRoute.AlternateNumbers),
                tag = "drawer_alternate_numbers",
                onClick = { onNavigateSubRoute(AppRoute.AlternateNumbers) }
            )
            DrawerItem(
                label = "النسخ الاحتياطي والاستعادة",
                icon = AlKamelIcons.Backup,
                selected = isRouteSelected(AppRoute.Backup),
                tag = "drawer_backup",
                onClick = { onNavigateSubRoute(AppRoute.Backup) }
            )
            DrawerItem(
                label = stringResource(R.string.action_open_sms_archive),
                icon = AlKamelIcons.SmsArchive,
                selected = false,
                tag = "drawer_sms_archive",
                onClick = onOpenSmsArchive
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = AlKamelSpacing.md, vertical = AlKamelSpacing.xs),
                color = ext.cardBorder
            )
            DrawerGroupLabel("النظام والهوية")

            DrawerItem(
                label = "تحسين العمل في الخلفية",
                icon = AlKamelIcons.Battery,
                selected = false,
                badgeText = if (dashboardState.batteryOptimizedIgnored) "مفعّل" else "مطلوب",
                badgeTone = if (dashboardState.batteryOptimizedIgnored) BadgeTone.SUCCESS else BadgeTone.WARNING,
                tag = "drawer_battery",
                onClick = onOpenBatterySettings
            )
            DrawerItem(
                label = "نظام التصميم والهوية البصرية",
                icon = AlKamelIcons.DesignSystem,
                selected = isRouteSelected(AppRoute.DesignSystemPreview),
                tag = "drawer_design_system",
                onClick = { onNavigateSubRoute(AppRoute.DesignSystemPreview) }
            )

            Spacer(modifier = Modifier.height(AlKamelSpacing.md))
        }
    }
}

@Composable
private fun DrawerGroupLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = AlKamelTheme.colors.textMuted,
        modifier = Modifier.padding(
            horizontal = AlKamelSpacing.lg,
            vertical = AlKamelSpacing.xs
        )
    )
}

@Composable
private fun DrawerItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    tag: String,
    badgeText: String? = null,
    badgeTone: BadgeTone = BadgeTone.NEUTRAL,
    onClick: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val selectedBg = if (ext.isDark) ext.brandOrange.copy(alpha = 0.18f) else AlkamelColors.BrandOrangeSoft
    val selectedFg = if (ext.isDark) ext.brandOrange else AlkamelColors.BrandOrangeDeep
    NavigationDrawerItem(
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        selected = selected,
        onClick = onClick,
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AlKamelSizes.iconMedium)
            )
        },
        badge = badgeText?.let {
            {
                AlKamelBadge(label = it, tone = badgeTone, showDot = false)
            }
        },
        shape = RoundedCornerShape(AlkamelDimens.CardCornerSmall),
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = selectedBg,
            selectedIconColor = selectedFg,
            selectedTextColor = selectedFg,
            unselectedContainerColor = Color.Transparent,
            unselectedIconColor = if (ext.isDark) MaterialTheme.colorScheme.onSurfaceVariant else ext.textMuted,
            unselectedTextColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = Modifier
            .padding(horizontal = AlKamelSpacing.sm, vertical = 2.dp)
            .testTag(tag)
    )
}
