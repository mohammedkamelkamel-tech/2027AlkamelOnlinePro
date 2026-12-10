package ye.alkamel.cardsender.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ye.alkamel.cardsender.Operation
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBrandedHeader
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelLoadingIndicator
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.BentoQuickShortcutTile
import ye.alkamel.cardsender.ui.components.BentoVerticalShortcut3D
import ye.alkamel.cardsender.ui.components.BentoWalletCard
import ye.alkamel.cardsender.ui.components.Button3DVariant
import ye.alkamel.cardsender.ui.components.CurvedSalesBezierChart
import ye.alkamel.cardsender.ui.components.DailySalesPoint
import ye.alkamel.cardsender.ui.components.FeatureActionCard
import ye.alkamel.cardsender.ui.components.GradientButton3D
import ye.alkamel.cardsender.ui.components.HeroCard3D
import ye.alkamel.cardsender.ui.components.Recessed3D
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.components.Surface3D
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.theme.AlKamelAnimatedReveal
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import ye.alkamel.cardsender.ui.viewmodel.DashboardUiState
import java.util.Locale

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    listState: LazyListState,
    onOpenDrawer: () -> Unit,
    onRefresh: () -> Unit,
    onSelectSim: (Int) -> Unit,
    onToggleServices: (Boolean) -> Unit,
    onOpenTab: (AppRoute) -> Unit,
    onNavigateSubRoute: (AppRoute) -> Unit,
    onOpenSmsArchive: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenQuickSend: (Boolean) -> Unit = {}
) {
    val ext = AlKamelTheme.colors
    var pendingServiceToggle by remember { mutableStateOf<Boolean?>(null) }
    var selectedChartPoint by remember(state.visibleLast7DaysSales) {
        mutableStateOf<DailySalesPoint?>(state.visibleLast7DaysSales.lastOrNull())
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Branded 3D Header matching HTML preview (Tri-Color Cart + Title + Quick Send + Dark/Light + Notifications)
        AlKamelBrandedHeader(
            title = "الكامل اونلاين برو",
            subtitle = state.todayDateArabic.ifBlank { "نظام إدارة الكروت والمحافظ" },
            badgeCount = state.totalAlertBadgeCount,
            drawerTag = "dashboard_drawer_button",
            themeToggleTag = "dashboard_theme_toggle_button",
            notificationsTag = "dashboard_notifications_button",
            quickSendTag = "header_quick_send_button",
            onOpenDrawer = onOpenDrawer,
            onQuickSend = { onOpenQuickSend(false) },
            onOpenNotifications = { onNavigateSubRoute(AppRoute.Notifications) }
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .testTag("dashboard_lazy_column"),
                contentPadding = PaddingValues(
                    horizontal = AlkamelDimens.ScreenPadding,
                    vertical = AlKamelSpacing.sm
                ),
                verticalArrangement = Arrangement.spacedBy(AlkamelDimens.GridSpacing)
            ) {
                if (state.isLoading) {
                    item {
                        AlKamelLoadingIndicator(message = "جارٍ قراءة بيانات المخزون والمبيعات…")
                    }
                }

                // 1. Interactive 3D Tri-Color Executive Hero Card
                item {
                    ExecutiveBentoHeroCard3D(
                        state = state,
                        onOpenSales = { onOpenTab(AppRoute.Sales) },
                        onSellCard = { onOpenQuickSend(false) },
                        onOpenLoans = { onNavigateSubRoute(AppRoute.Loans) },
                        onRequestToggleServices = { target -> pendingServiceToggle = target }
                    )
                }

                // 2. 4-Column Vertical 3D Bento Shortcut Grid (Exact HTML Screen 1 parity)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BentoVerticalShortcut3D(
                            title = "مخزون الكروت",
                            badge = ArabicTextFormat.number(state.visibleStock),
                            icon = AlKamelIcons.NavInventoryActive,
                            accentColor = ext.brandRed,
                            modifier = Modifier.weight(1f),
                            tag = "kpi_inventory_card",
                            onClick = { onOpenTab(AppRoute.Inventory) }
                        )
                        BentoVerticalShortcut3D(
                            title = "المحافظ",
                            badge = "${ArabicTextFormat.number(state.activeWalletsCount)} نشطة",
                            icon = AlKamelIcons.Loans,
                            accentColor = ext.brandOrange,
                            modifier = Modifier.weight(1f),
                            tag = "kpi_wallets_card",
                            onClick = { onOpenTab(AppRoute.Sales) }
                        )
                        BentoVerticalShortcut3D(
                            title = "السلف",
                            badge = ArabicTextFormat.number(state.activeLoansCount),
                            icon = AlKamelIcons.Collection,
                            accentColor = ext.brandBlue,
                            modifier = Modifier.weight(1f),
                            tag = "kpi_loans_card",
                            onClick = { onNavigateSubRoute(AppRoute.Loans) }
                        )
                        BentoVerticalShortcut3D(
                            title = "التقارير",
                            badge = "PDF",
                            icon = AlKamelIcons.SalesReport,
                            accentColor = ext.brandRed,
                            modifier = Modifier.weight(1f),
                            tag = "kpi_collection_card",
                            onClick = { onNavigateSubRoute(AppRoute.SalesReport) }
                        )
                    }
                }

                // 3. Persistent 3D SIM Scope Selector (All / SIM 1 / SIM 2)
                item {
                    SimSelectorBar(
                        selectedSim = state.selectedSim,
                        onSelect = onSelectSim,
                        includeAll = true
                    )
                }

                // 4. Interactive Cubic Bezier Tri-Color Sales Chart (100% Real 7-Day Sales Data)
                item {
                    val activePoint = selectedChartPoint ?: state.visibleLast7DaysSales.lastOrNull()
                    val readoutText = if (activePoint != null) {
                        "${activePoint.dayLabel}: ${ArabicTextFormat.riyal(activePoint.totalValue)}"
                    } else {
                        "اليوم: ${ArabicTextFormat.riyal(state.visibleTodaySalesValue)}"
                    }
                    Surface3D(
                        cornerRadius = 24.dp,
                        contentPadding = PaddingValues(16.dp),
                        tag = "dashboard_sales_chart"
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "حركة المبيعات (آخر 7 أيام)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = readoutText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ext.brandOrange
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(AlkamelDimens.PillCorner),
                                color = ext.brandBlue.copy(alpha = if (ext.isDark) 0.18f else 0.12f),
                                border = BorderStroke(1.dp, ext.brandBlue.copy(alpha = if (ext.isDark) 0.35f else 0.45f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(AlkamelDimens.PillCorner))
                                    .clickable { onNavigateSubRoute(AppRoute.SalesReport) }
                            ) {
                                Text(
                                    text = "أسبوعي",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ext.brandBlue,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        CurvedSalesBezierChart(
                            points = state.visibleLast7DaysSales,
                            heightDp = 114.dp,
                            onPointSelected = { selectedChartPoint = it }
                        )
                    }
                }

                // 5. Connected 3D Wallets Row (Real AutoWalletDb Wallets — Orange OneCash / Blue Jawali / Red Jaib)
                item {
                    SectionHeader(
                        title = "المحافظ المتصلة",
                        actionLabel = "إدارة المحافظ",
                        onAction = { onNavigateSubRoute(AppRoute.AutoWallets) }
                    )
                }

                if (state.wallets.isNotEmpty()) {
                    item {
                        LazyRow(
                            modifier = Modifier.testTag("dashboard_wallets_row"),
                            horizontalArrangement = Arrangement.spacedBy(AlkamelDimens.GridSpacing)
                        ) {
                            itemsIndexed(state.wallets, key = { _, w -> w.id }) { idx, wallet ->
                                val balanceStr = if (wallet.balance > 0.0) {
                                    String.format(Locale.US, "%,.0f ر.ي", wallet.balance)
                                } else {
                                    "${ArabicTextFormat.number(wallet.subscribersCount)} مشترك"
                                }
                                BentoWalletCard(
                                    name = wallet.name,
                                    senderAddress = wallet.senderAddress,
                                    balanceText = balanceStr,
                                    enabled = wallet.enabled,
                                    subscribersCount = wallet.subscribersCount,
                                    fallbackIndex = idx,
                                    tag = "dashboard_wallet_card_${wallet.id}",
                                    onClick = { onNavigateSubRoute(AppRoute.AutoWallets) }
                                )
                            }
                        }
                    }
                } else {
                    item {
                        AlKamelCard(
                            onClick = { onNavigateSubRoute(AppRoute.AutoWallets) },
                            tag = "dashboard_wallets_empty_prompt"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "أضف محافظك للتحويل التلقائي",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        WalletIdentityChip("ون كاش", ext.brandOrange)
                                        WalletIdentityChip("جوالي", ext.brandBlue)
                                        WalletIdentityChip("جيب", ext.brandRed)
                                    }
                                }
                                Icon(
                                    imageVector = AlKamelIcons.Chevron,
                                    contentDescription = null,
                                    tint = ext.textMuted
                                )
                            }
                        }
                    }
                }

                // 6. Queue & SMS Archive Compact 3D Bento Strip (preserves kpi_queue_card tag)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlkamelDimens.GridSpacing)
                    ) {
                        BentoQuickShortcutTile(
                            title = "طابور الإرسال",
                            value = if (state.pendingQueueCount > 0) {
                                "${ArabicTextFormat.number(state.pendingQueueCount)} معلّقة"
                            } else {
                                "آمن ومستقر"
                            },
                            subtitle = if (state.reviewQueueCount > 0) {
                                "${ArabicTextFormat.number(state.reviewQueueCount)} للمراجعة"
                            } else {
                                "لا توجد عمليات معلقة"
                            },
                            icon = AlKamelIcons.Queue,
                            accentColor = if (state.reviewQueueCount > 0) ext.brandRed else ext.brandBlue,
                            modifier = Modifier.weight(1f),
                            tag = "kpi_queue_card",
                            onClick = { onOpenTab(AppRoute.Operations) }
                        )
                        BentoQuickShortcutTile(
                            title = "أرشيف SMS",
                            value = "5 رسائل/شخص",
                            subtitle = "أحدث رسائل الكروت الصادرة",
                            icon = AlKamelIcons.SmsArchive,
                            accentColor = ext.brandOrange,
                            modifier = Modifier.weight(1f),
                            tag = "quick_sms_archive",
                            onClick = onOpenSmsArchive
                        )
                    }
                }

                // 7. Contextual Smart Attention Strip (only shown when real alerts exist)
                val needsAttention = !state.batteryOptimizedIgnored ||
                    state.visibleLowStockAlerts.isNotEmpty() ||
                    state.reviewQueueCount > 0

                if (needsAttention) {
                    item {
                        AlKamelAnimatedReveal(visible = true) {
                            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                                SectionHeader(title = "تنبيهات تستدعي الانتباه")
                                if (!state.batteryOptimizedIgnored) {
                                    FeatureActionCard(
                                        title = "تفعيل العمل في الخلفية مطلوب",
                                        subtitle = "استثنِ التطبيق من قيود البطارية لضمان استقبال رسائل المحافظ دون تأخير",
                                        icon = AlKamelIcons.Battery,
                                        badgeText = "إعداد",
                                        accentColor = ext.brandOrange,
                                        onClick = onOpenBatterySettings,
                                        tag = "dash_attention_battery"
                                    )
                                }
                                if (state.reviewQueueCount > 0) {
                                    FeatureActionCard(
                                        title = "عمليات بحاجة لمراجعة يدوية",
                                        subtitle = "يوجد ${ArabicTextFormat.number(state.reviewQueueCount)} عملية في الطابور متوقفة للحماية",
                                        icon = AlKamelIcons.Warning,
                                        badgeText = ArabicTextFormat.number(state.reviewQueueCount),
                                        accentColor = ext.brandRed,
                                        onClick = { onOpenTab(AppRoute.Operations) },
                                        tag = "dash_attention_review"
                                    )
                                }
                                if (state.visibleLowStockAlerts.isNotEmpty()) {
                                    val first = state.visibleLowStockAlerts.first()
                                    FeatureActionCard(
                                        title = "تنبيه انخفاض المخزون (${ArabicTextFormat.number(state.visibleLowStockAlerts.size)} فئة)",
                                        subtitle = "أول فئة منخفضة: ${ArabicTextFormat.riyal(first.amount)} (${ArabicTextFormat.simLabel(first.sim)}) المتبقي ${ArabicTextFormat.number(first.remaining)}",
                                        icon = AlKamelIcons.StockAlert,
                                        badgeText = "مراجعة",
                                        accentColor = ext.brandRed,
                                        onClick = { onNavigateSubRoute(AppRoute.StockAlerts) },
                                        tag = "dash_attention_low_stock"
                                    )
                                }
                            }
                        }
                    }
                }

                // 8. Recent Live Operations (Max 3 real records)
                item {
                    SectionHeader(
                        title = "أحدث العمليات",
                        actionLabel = "السجل الكامل",
                        onAction = { onOpenTab(AppRoute.Operations) }
                    )
                }

                if (state.recentOperations.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Queue,
                            title = "لا توجد عمليات مسجلة بعد",
                            description = "ستظهر هنا أحدث 3 عمليات إرسال أو مراجعة تلقائياً فور وصول الحوالات."
                        )
                    }
                } else {
                    items(state.recentOperations, key = { it.id }) { op ->
                        RecentOperationRow(
                            op = op,
                            onClick = { onOpenTab(AppRoute.Operations) }
                        )
                    }
                }

                // 9. Quick Refresh & Visual Identity Shortcut
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FeatureActionCard(
                            title = "معاينة نظام التصميم 3D",
                            subtitle = "الألوان الثلاثية والوضع الداكن والنهاري",
                            icon = AlKamelIcons.DesignSystem,
                            badgeText = "الهوية",
                            accentColor = ext.brandBlue,
                            onClick = { onNavigateSubRoute(AppRoute.DesignSystemPreview) },
                            modifier = Modifier.weight(1f),
                            tag = "dash_open_design_system"
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(AlKamelSpacing.md)) }
            }
        }
    }

    pendingServiceToggle?.let { targetEnabled ->
        AlKamelConfirmDialog(
            title = if (targetEnabled) "تشغيل الإرسال التلقائي" else "تفعيل وضع الصيانة",
            message = if (targetEnabled) {
                "سيتم استئناف الإرسال التلقائي ومعالجة أي حوالات جاهزة في الطابور فورًا."
            } else {
                "سيتم إيقاف الإرسال التلقائي مؤقتًا، وستبقى الحوالات الجديدة محفوظة في الطابور بأمان حتى إعادة التشغيل."
            },
            confirmLabel = if (targetEnabled) "تشغيل الآن" else "إيقاف مؤقت",
            isDestructive = !targetEnabled,
            onConfirm = {
                pendingServiceToggle = null
                onToggleServices(targetEnabled)
            },
            onDismiss = { pendingServiceToggle = null }
        )
    }
}

@Composable
private fun ExecutiveBentoHeroCard3D(
    state: DashboardUiState,
    onOpenSales: () -> Unit,
    onSellCard: () -> Unit,
    onOpenLoans: () -> Unit,
    onRequestToggleServices: (Boolean) -> Unit
) {
    val ext = AlKamelTheme.colors
    val formattedWalletBalance = String.format(Locale.US, "%,.0f ر.ي", state.totalWalletBalance)

    HeroCard3D(
        brush = AlkamelColors.ExecutiveHeroGradient,
        cornerRadius = 26.dp,
        enableTilt = true,
        maxTiltAngle = 12f,
        contentPadding = PaddingValues(18.dp)
    ) {
        // Header Row: Today's Sales Total + Live Status Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenSales)
                .testTag("kpi_sales_card"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "إجمالي مبيعات اليوم",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.90f)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = ArabicTextFormat.riyal(state.visibleTodaySalesValue),
                    style = MaterialTheme.typography.displaySmall.copy(fontSize = 32.sp),
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${ArabicTextFormat.number(state.visibleTodaySalesCount)} عملية اليوم • ${
                        if (state.servicesEnabled) "الإرسال التلقائي نشط" else "النظام في وضع الصيانة"
                    }",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(AlkamelDimens.PillCorner),
                color = Color.Black.copy(alpha = 0.28f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (state.servicesEnabled) Color(0xFF34D399) else AlkamelColors.BrandRed)
                    )
                    Text(
                        text = if (state.servicesEnabled) "نشط" else "صيانة",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Dark Recessed 3D Inner Bar matching HTML Hero Card Wallet Balance Bar
        Recessed3D(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 18.dp,
            darkOverride = true,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AlkamelColors.RoyalBlue3DGradient),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Loans,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "إجمالي الرصيد بالمحافظ",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = formattedWalletBalance,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = ArabicTextFormat.simStockSummary(state.stockSim1, state.stockSim2),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    onClick = { onRequestToggleServices(!state.servicesEnabled) },
                    shape = RoundedCornerShape(AlkamelDimens.PillCorner),
                    color = if (state.servicesEnabled) Color.White.copy(alpha = 0.14f) else ext.success,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("dashboard_toggle_services_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Maintenance,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (state.servicesEnabled) "صيانة" else "تشغيل",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Side-by-Side 3D Action Buttons matching HTML: «بيع كرت» (Orange-Red) & «تحصيل سلفة» (Royal Blue)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GradientButton3D(
                text = "بيع كرت",
                icon = AlKamelIcons.Bolt,
                variant = Button3DVariant.ORANGE_RED,
                cornerRadius = 16.dp,
                minHeight = 48.dp,
                modifier = Modifier.weight(1f),
                tag = "quick_add_cards",
                onClick = onSellCard
            )
            GradientButton3D(
                text = "تحصيل سلفة",
                icon = AlKamelIcons.Collection,
                variant = Button3DVariant.ROYAL_BLUE,
                cornerRadius = 16.dp,
                minHeight = 48.dp,
                modifier = Modifier.weight(1f),
                tag = "quick_loans",
                onClick = onOpenLoans
            )
        }
    }
}

@Composable
private fun WalletIdentityChip(name: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(AlkamelDimens.PillCorner),
        color = color.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.36f))
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun RecentOperationRow(op: Operation, onClick: () -> Unit) {
    val ext = AlKamelTheme.colors
    val (statusLabel, tone, accent) = when (op.status.uppercase()) {
        "SENT", "SUCCESS" -> Triple("تم الإرسال", BadgeTone.SUCCESS, ext.success)
        "REVIEW" -> Triple("مراجعة", BadgeTone.DANGER, ext.brandRed)
        "FAILED" -> Triple("فشل", BadgeTone.DANGER, ext.brandRed)
        else -> Triple("قيد التنفيذ", BadgeTone.WARNING, ext.brandOrange)
    }

    AlKamelListItem(
        title = "${ArabicTextFormat.riyal(op.amount)} • ${ArabicTextFormat.ltr(op.phone)}",
        subtitle = if (op.card.isNotBlank()) {
            "كرت: ${ArabicTextFormat.ltr(op.card)}"
        } else {
            op.error.ifBlank { "عملية نظام مسجلة" }
        },
        meta = "${ArabicTextFormat.ltr(op.time)} • ${ArabicTextFormat.simLabel(op.sim)}",
        leadingIcon = AlKamelIcons.Sales,
        accentColor = accent,
        trailingBadgeLabel = statusLabel,
        trailingBadgeTone = tone,
        showChevron = true,
        onClick = onClick
    )
}
