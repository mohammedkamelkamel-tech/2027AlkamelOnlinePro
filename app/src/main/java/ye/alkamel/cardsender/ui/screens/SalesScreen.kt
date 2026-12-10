package ye.alkamel.cardsender.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ye.alkamel.cardsender.AutoWallet
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.Sale
import ye.alkamel.cardsender.WalletOperation
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelBrandedHeader
import ye.alkamel.cardsender.ui.components.AlKamelChoiceChipsRow
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.BentoQuickShortcutTile
import ye.alkamel.cardsender.ui.components.Button3DVariant
import ye.alkamel.cardsender.ui.components.FeatureActionCard
import ye.alkamel.cardsender.ui.components.GradientButton3D
import ye.alkamel.cardsender.ui.components.Recessed3D
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class WalletHubSnapshot(
    val wallets: List<AutoWallet> = emptyList(),
    val balances: Map<Long, Double> = emptyMap(),
    val subscriberCounts: Map<Long, Int> = emptyMap(),
    val latestOpsByWallet: Map<Long, WalletOperation> = emptyMap()
) {
    val totalBalance: Double get() = balances.values.sum()
    val activeCount: Int get() = wallets.count { it.enabled }
}

/**
 * Tab 3 («المحافظ»): 100% 3D HTML parity for Electronic Wallets (OneCash Orange / Jawali Blue / Jaib Crimson)
 * backed by real [AutoWalletDb] data, plus an instant 3D segmented switch to the full Confirmed Sales ledger.
 */
@Composable
fun SalesScreen(
    onOpenDrawer: () -> Unit,
    onNavigateSubRoute: (AppRoute) -> Unit,
    onDataChanged: () -> Unit = {},
    dataVersion: Int = 0,
    alertBadgeCount: Int = 0,
    onOpenQuickSend: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    val reloadToken = refreshKey + dataVersion

    var hubTab by rememberSaveable { mutableStateOf("WALLETS") } // WALLETS | SALES
    var selectedSim by rememberSaveable { mutableIntStateOf(0) }
    var periodFilter by rememberSaveable { mutableStateOf("today") } // today | all
    var query by rememberSaveable { mutableStateOf("") }
    var selectedSale by remember { mutableStateOf<Sale?>(null) }

    val walletSnapshot = remember(reloadToken) {
        runCatching {
            AutoWalletDb(context).use { db ->
                val wallets = db.getAllWallets()
                val balances = db.getLatestBalancesByWallet()
                val subs = db.getSubscriberCountsByWallet()
                val ops = db.getOperations(limit = 60)
                val latestByWallet = mutableMapOf<Long, WalletOperation>()
                ops.forEach { op ->
                    if (!latestByWallet.containsKey(op.walletId)) {
                        latestByWallet[op.walletId] = op
                    }
                }
                WalletHubSnapshot(
                    wallets = wallets,
                    balances = balances,
                    subscriberCounts = subs,
                    latestOpsByWallet = latestByWallet
                )
            }
        }.getOrDefault(WalletHubSnapshot())
    }

    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val allSimSales = remember(selectedSim, reloadToken) {
        if (selectedSim == 0) CardStore.sales(context) else CardStore.sales(context, selectedSim)
    }
    val todaySales = remember(allSimSales, todayKey) {
        allSimSales.filter { it.time.startsWith(todayKey) }
    }
    val displayedSales = remember(allSimSales, todaySales, periodFilter, query) {
        val base = if (periodFilter == "today") todaySales else allSimSales
        val q = query.trim()
        if (q.isEmpty()) base else base.filter {
            it.card.contains(q, ignoreCase = true) ||
                it.phone.contains(q, ignoreCase = true) ||
                it.amount.toString().contains(q)
        }
    }

    fun copyText(label: String, value: String) {
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "تم نسخ $label", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelBrandedHeader(
            title = if (hubTab == "WALLETS") "المحافظ الإلكترونية" else "سجل المبيعات",
            subtitle = if (hubTab == "WALLETS") {
                "${ArabicTextFormat.number(walletSnapshot.activeCount)} نشطة من ${ArabicTextFormat.number(walletSnapshot.wallets.size)} محفظة"
            } else {
                "السجل المؤكد • ${ArabicTextFormat.number(allSimSales.size)} كرت"
            },
            badgeCount = alertBadgeCount,
            drawerTag = "sales_drawer_button",
            themeToggleTag = "sales_theme_toggle_button",
            notificationsTag = "sales_notifications_button",
            quickSendTag = "sales_quick_send_button",
            onOpenDrawer = onOpenDrawer,
            onQuickSend = onOpenQuickSend,
            onOpenNotifications = { onNavigateSubRoute(AppRoute.Notifications) }
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                horizontal = AlkamelDimens.ScreenPadding,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(AlkamelDimens.GridSpacing)
        ) {
            // 3D Recessed Segmented Mode Switcher (Wallets | Sales Ledger)
            item {
                Recessed3D(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isWallets = hubTab == "WALLETS"
                        if (isWallets) {
                            GradientButton3D(
                                text = "المحافظ (${ArabicTextFormat.number(walletSnapshot.wallets.size)})",
                                icon = AlKamelIcons.Loans,
                                variant = Button3DVariant.ROYAL_BLUE,
                                cornerRadius = 14.dp,
                                minHeight = 42.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                                tag = "sales_mode_wallets",
                                onClick = { hubTab = "WALLETS" }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .testTag("sales_mode_wallets")
                                    .clickable { hubTab = "WALLETS" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "المحافظ (${ArabicTextFormat.number(walletSnapshot.wallets.size)})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.textMuted
                                )
                            }
                        }

                        if (!isWallets) {
                            GradientButton3D(
                                text = "المبيعات (${ArabicTextFormat.number(allSimSales.size)})",
                                icon = AlKamelIcons.Sales,
                                variant = Button3DVariant.ORANGE_RED,
                                cornerRadius = 14.dp,
                                minHeight = 42.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                                tag = "sales_mode_sales",
                                onClick = { hubTab = "SALES" }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .testTag("sales_mode_sales")
                                    .clickable { hubTab = "SALES" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "المبيعات (${ArabicTextFormat.number(allSimSales.size)})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.textMuted
                                )
                            }
                        }
                    }
                }
            }

            if (hubTab == "WALLETS") {
                // HTML Screen 3 Header Row + Total Balance Pill
                item {
                    val totalBalanceStr = String.format(Locale.US, "%,.0f ر.ي", walletSnapshot.totalBalance)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "المحافظ الإلكترونية",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "ون كاش (برتقالي) • جوالي (أزرق) • جيب (أحمر)",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = AlkamelColors.BrandBlueBright.copy(alpha = if (ext.isDark) 0.18f else 0.12f),
                            border = BorderStroke(1.dp, AlkamelColors.BrandBlueBright.copy(alpha = 0.36f))
                        ) {
                            Text(
                                text = "الإجمالي: $totalBalanceStr",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Black,
                                color = AlkamelColors.BrandBlueBright,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (walletSnapshot.wallets.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Loans,
                            title = "لا توجد محافظ مضافة بعد",
                            description = "أضف محافظك (ون كاش، جوالي، جيب أو أي محفظة أخرى) مع صيغة رسالة الحوالة لتفعيل التحويل التلقائي للعملاء.",
                            actionLabel = "+ إضافة محفظة جديدة",
                            onAction = { onNavigateSubRoute(AppRoute.AutoWallets) }
                        )
                    }
                } else {
                    itemsIndexed(walletSnapshot.wallets, key = { _, w -> "wallet_3d_${w.id}" }) { idx, wallet ->
                        val balance = walletSnapshot.balances[wallet.id]
                        val subCount = walletSnapshot.subscriberCounts[wallet.id] ?: 0
                        val latestOp = walletSnapshot.latestOpsByWallet[wallet.id]
                        FullWalletCard3D(
                            wallet = wallet,
                            balance = balance,
                            subscribersCount = subCount,
                            latestOp = latestOp,
                            fallbackIndex = idx,
                            onToggleEnabled = { newEnabled ->
                                runCatching {
                                    AutoWalletDb(context).use { db ->
                                        db.setWalletEnabled(wallet.id, newEnabled)
                                    }
                                }
                                refreshKey++
                                onDataChanged()
                                Toast.makeText(
                                    context,
                                    if (newEnabled) "تم تفعيل محفظة ${wallet.name}" else "تم إيقاف محفظة ${wallet.name}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onOpenWallet = { onNavigateSubRoute(AppRoute.AutoWallets) }
                        )
                    }
                }

                // Manage / Add New Wallet CTA
                item {
                    GradientButton3D(
                        text = "+ إضافة وإدارة المحافظ والمشتركين",
                        icon = AlKamelIcons.AddCard,
                        variant = Button3DVariant.ORANGE_RED,
                        cornerRadius = 18.dp,
                        minHeight = 50.dp,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "sales_add_wallet_btn",
                        onClick = { onNavigateSubRoute(AppRoute.AutoWallets) }
                    )
                }

                item {
                    FeatureActionCard(
                        title = "التقارير والإحصائيات التفصيلية",
                        subtitle = "رسوم المبيعات، تفصيل الفئات، ومشاركة التقارير",
                        icon = AlKamelIcons.SalesReport,
                        badgeText = "عرض",
                        accentColor = AlkamelColors.BrandBlueBright,
                        onClick = { onNavigateSubRoute(AppRoute.SalesReport) },
                        tag = "sales_open_report_btn"
                    )
                }
            } else {
                // Full Confirmed Sales Ledger Mode (100% real CardStore.sales preserved)
                item {
                    SimSelectorBar(
                        selectedSim = selectedSim,
                        onSelect = { selectedSim = it },
                        includeAll = true
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlkamelDimens.GridSpacing)
                    ) {
                        BentoQuickShortcutTile(
                            title = "مبيعات اليوم",
                            value = ArabicTextFormat.number(todaySales.size),
                            subtitle = ArabicTextFormat.riyal(todaySales.sumOf { it.amount }),
                            icon = AlKamelIcons.Sales,
                            accentColor = ext.brandOrange,
                            modifier = Modifier.weight(1f)
                        )
                        BentoQuickShortcutTile(
                            title = "الإجمالي الكلي",
                            value = ArabicTextFormat.riyal(allSimSales.sumOf { it.amount }),
                            subtitle = "${ArabicTextFormat.number(allSimSales.size)} كرت مؤكد",
                            icon = AlKamelIcons.Trend,
                            accentColor = ext.brandBlue,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item {
                    FeatureActionCard(
                        title = "التقارير والإحصائيات التفصيلية",
                        subtitle = "الرسوم البيانية، تصفية الفترات، تفصيل الفئات، والنسخ والمشاركة",
                        icon = AlKamelIcons.SalesReport,
                        badgeText = "عرض",
                        accentColor = ext.brandBlue,
                        onClick = { onNavigateSubRoute(AppRoute.SalesReport) },
                        tag = "sales_open_report_btn"
                    )
                }

                item {
                    AlKamelSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = "ابحث برقم الكرت أو رقم العميل أو الفئة…",
                        tag = "sales_search_bar"
                    )
                }

                item {
                    AlKamelChoiceChipsRow(
                        items = listOf(
                            "today" to "مبيعات اليوم (${ArabicTextFormat.number(todaySales.size)})",
                            "all" to "كل المبيعات (${ArabicTextFormat.number(allSimSales.size)})"
                        ),
                        selected = periodFilter,
                        onSelect = { periodFilter = it }
                    )
                }

                item {
                    SectionHeader(title = "سجل المبيعات (${ArabicTextFormat.number(displayedSales.size)})")
                }

                if (displayedSales.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.NavSalesActive,
                            title = if (query.isNotBlank()) "لا توجد نتائج مطابقة" else "لا توجد مبيعات في هذا النطاق",
                            description = if (query.isNotBlank()) "تحقق من رقم الكرت أو الهاتف وجرّب التبديل إلى «كل المبيعات»."
                            else "تُسجّل المبيعات تلقائياً فور تأكيد تسليم الكرت عبر SMS."
                        )
                    }
                } else {
                    itemsIndexed(displayedSales.take(200), key = { idx, s -> "${s.card}_${s.time}_$idx" }) { _, sale ->
                        AlKamelListItem(
                            title = "${ArabicTextFormat.riyal(sale.amount)} • ${ArabicTextFormat.ltr(sale.phone)}",
                            subtitle = "رقم الكرت: ${ArabicTextFormat.ltr(sale.card)}",
                            meta = ArabicTextFormat.ltr(sale.time),
                            leadingIcon = AlKamelIcons.Sales,
                            accentColor = ext.success,
                            trailingBadgeLabel = ArabicTextFormat.simLabel(sale.sim),
                            trailingBadgeTone = if (sale.sim == 2) BadgeTone.SIM2 else BadgeTone.SIM1,
                            showChevron = true,
                            onClick = { selectedSale = sale }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    selectedSale?.let { sale ->
        AlKamelBottomSheet(
            title = "تفاصيل عملية البيع",
            subtitle = "${ArabicTextFormat.riyal(sale.amount)} • ${ArabicTextFormat.simLabel(sale.sim)}",
            onDismiss = { selectedSale = null }
        ) {
            AlKamelListItem(
                title = "رقم الكرت",
                subtitle = ArabicTextFormat.ltr(sale.card),
                leadingIcon = AlKamelIcons.Card
            )
            AlKamelListItem(
                title = "رقم المستلم",
                subtitle = ArabicTextFormat.ltr(sale.phone),
                meta = ArabicTextFormat.ltr(sale.time),
                leadingIcon = AlKamelIcons.AlternateNumbers
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
            ) {
                AlKamelPrimaryButton(
                    text = "نسخ الكرت",
                    icon = AlKamelIcons.Copy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        copyText("رقم الكرت", sale.card)
                        selectedSale = null
                    }
                )
                AlKamelOutlinedButton(
                    text = "نسخ الرقم",
                    icon = AlKamelIcons.Copy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        copyText("رقم الهاتف", sale.phone)
                        selectedSale = null
                    }
                )
            }
        }
    }
}

/**
 * Full-width Interactive 3D Gradient Wallet Card matching HTML Screen 3:
 * Orange for OneCash (ون كاش), Royal Blue for Jawali (جوالي), Crimson Red for Jaib (جيب).
 */
@Composable
private fun FullWalletCard3D(
    wallet: AutoWallet,
    balance: Double?,
    subscribersCount: Int,
    latestOp: WalletOperation?,
    fallbackIndex: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenWallet: () -> Unit
) {
    val accent = AlkamelColors.walletAccent(wallet.name, fallbackIndex)
    val gradient = AlkamelColors.walletGradient(wallet.name, fallbackIndex)
    val shape = RoundedCornerShape(26.dp)
    val balanceText = balance?.let { String.format(Locale.US, "%,.0f ر.ي", it) } ?: "0 ر.ي"
    val previewSms = latestOp?.rawMessage?.ifBlank { null }
        ?: wallet.sampleMessage.ifBlank { "صيغة القراءة التلقائية جاهزة للعمل" }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wallet_full_card_${wallet.id}")
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = accent.copy(alpha = 0.45f),
                spotColor = accent.copy(alpha = 0.50f)
            )
            .clip(shape)
            .background(gradient)
            .border(1.dp, Color.White.copy(alpha = 0.28f), shape)
            .drawWithContent {
                drawContent()
                drawLine(
                    color = Color.White.copy(alpha = 0.42f),
                    start = Offset(18.dp.toPx(), 1.dp.toPx()),
                    end = Offset(size.width - 18.dp.toPx(), 1.dp.toPx()),
                    strokeWidth = 1.4.dp.toPx()
                )
                drawLine(
                    color = Color.Black.copy(alpha = 0.30f),
                    start = Offset(18.dp.toPx(), size.height - 1.5.dp.toPx()),
                    end = Offset(size.width - 18.dp.toPx(), size.height - 1.5.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
            }
            .clickable(onClick = onOpenWallet)
            .padding(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Row: Wallet Icon + Name + Live Status Pill + Active Switch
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
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.20f))
                            .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Loans,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = wallet.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${ArabicTextFormat.number(subscribersCount)} مشترك مسجل",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(AlkamelDimens.PillCorner),
                        color = Color.Black.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                    ) {
                        Text(
                            text = if (wallet.enabled) "نشطة" else "متوقفة",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    Switch(
                        checked = wallet.enabled,
                        onCheckedChange = onToggleEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color.Black.copy(alpha = 0.35f),
                            uncheckedThumbColor = Color.White.copy(alpha = 0.80f),
                            uncheckedTrackColor = Color.Black.copy(alpha = 0.22f),
                            uncheckedBorderColor = Color.White.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.testTag("wallet_toggle_${wallet.id}")
                    )
                }
            }

            // Middle Row: Bold Balance + Monospace Sender Address
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "الرصيد المرصود",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.80f)
                    )
                    Text(
                        text = balanceText,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                }
                Text(
                    text = ArabicTextFormat.ltr(wallet.senderAddress),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Bottom Frosted SMS Preview Strip matching HTML
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.24f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = previewSms,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
