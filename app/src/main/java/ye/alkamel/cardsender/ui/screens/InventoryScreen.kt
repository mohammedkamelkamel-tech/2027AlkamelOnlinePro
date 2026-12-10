package ye.alkamel.cardsender.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.StockNotification
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelBrandedHeader
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelDangerButton
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.Button3DVariant
import ye.alkamel.cardsender.ui.components.FeatureActionCard
import ye.alkamel.cardsender.ui.components.GradientButton3D
import ye.alkamel.cardsender.ui.components.RadialStockRing
import ye.alkamel.cardsender.ui.components.Recessed3D
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.components.Surface3D
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun InventoryScreen(
    onOpenDrawer: () -> Unit,
    onNavigateSubRoute: (AppRoute) -> Unit,
    onDataChanged: () -> Unit = {},
    dataVersion: Int = 0,
    alertBadgeCount: Int = 0,
    onOpenQuickSend: (Int, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    val reloadToken = refreshKey + dataVersion
    var selectedSim by rememberSaveable { mutableIntStateOf(1) }
    var selectedCategory by rememberSaveable { mutableIntStateOf(-1) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCards by remember { mutableStateOf(setOf<String>()) }

    var pendingSingleDelete by remember { mutableStateOf<String?>(null) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var showRemoveFirstSheet by remember { mutableStateOf(false) }
    var removeQuantityText by remember { mutableStateOf("") }

    val categories = remember(selectedSim, reloadToken) { CardStore.categories(context, selectedSim) }
    val activeCategory = remember(categories, selectedCategory) {
        if (selectedCategory in categories) selectedCategory else categories.firstOrNull() ?: -1
    }
    val categoryCounts = remember(categories, selectedSim, reloadToken) {
        categories.associateWith { CardStore.count(context, it, selectedSim) }
    }
    val totalSimStock = remember(categoryCounts) {
        categoryCounts.values.sum()
    }
    val sim1Stock = remember(reloadToken) {
        CardStore.categories(context, 1).sumOf { CardStore.count(context, it, 1) }
    }
    val sim2Stock = remember(reloadToken) {
        CardStore.categories(context, 2).sumOf { CardStore.count(context, it, 2) }
    }
    val maxCategoryCount = remember(categoryCounts) {
        (categoryCounts.values.maxOrNull() ?: 1).coerceAtLeast(1)
    }
    val lowCount = remember(categories, categoryCounts, selectedSim, reloadToken) {
        categories.count { amount ->
            val t = StockNotification.getThreshold(context, amount, selectedSim)
            t > 0 && (categoryCounts[amount] ?: 0) <= t
        }
    }
    val stockHealthRatio = remember(categories, categoryCounts, lowCount, totalSimStock) {
        when {
            totalSimStock <= 0 -> 0f
            categories.isEmpty() -> 0f
            lowCount == 0 -> 0.88f
            else -> ((categories.size - lowCount).toFloat() / categories.size.toFloat()).coerceIn(0.18f, 0.92f)
        }
    }
    val cardsInCategory = remember(activeCategory, selectedSim, reloadToken) {
        if (activeCategory > 0) CardStore.cards(context, activeCategory, selectedSim) else emptyList()
    }
    val filteredCards = remember(cardsInCategory, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) cardsInCategory else cardsInCategory.filter { it.contains(q, ignoreCase = true) }
    }

    fun copyCard(card: String) {
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText("card", card))
        Toast.makeText(context, "تم نسخ رقم الكرت", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelBrandedHeader(
            title = "مخزون الكروت",
            subtitle = "${ArabicTextFormat.simLabel(selectedSim)} • ${ArabicTextFormat.number(totalSimStock)} كرت متاح",
            badgeCount = alertBadgeCount,
            drawerTag = "inventory_drawer_button",
            themeToggleTag = "inventory_theme_toggle_button",
            notificationsTag = "inventory_notifications_button",
            quickSendTag = "inventory_quick_send_button",
            onOpenDrawer = onOpenDrawer,
            onQuickSend = {
                val targetCat = if (activeCategory > 0) activeCategory else categories.firstOrNull() ?: 100
                onOpenQuickSend(targetCat, selectedSim)
            },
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
            item {
                SimSelectorBar(
                    selectedSim = selectedSim,
                    onSelect = {
                        selectedSim = it
                        selectedCards = emptySet()
                    }
                )
            }

            // Search Bar + 3D Orange-Red Add Cards Button (matching HTML Screen 2)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AlKamelSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "ابحث بالفئة أو رقم الكرت…",
                        modifier = Modifier.weight(1.1f),
                        tag = "inv_search_cards"
                    )
                    GradientButton3D(
                        text = "+ إضافة كروت",
                        variant = Button3DVariant.ORANGE_RED,
                        cornerRadius = 18.dp,
                        minHeight = 48.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.weight(0.9f),
                        tag = "inv_add_cards_btn",
                        onClick = { onNavigateSubRoute(AppRoute.AddCards) }
                    )
                }
            }

            // 3D Total Available Cards Bento Card with RadialStockRing & Move Action (HTML Screen 2 parity)
            item {
                val pctInt = (stockHealthRatio * 100f).toInt()
                Surface3D(
                    cornerRadius = 24.dp,
                    accentRightBarColor = AlkamelColors.BrandBlueBright,
                    enableTilt = true,
                    maxTiltAngle = 10f,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadialStockRing(
                                progress = stockHealthRatio,
                                percentageText = "$pctInt%",
                                sizeDp = 58.dp
                            )
                            Column {
                                Text(
                                    text = "إجمالي الكروت المتاحة",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.textMuted
                                )
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = ArabicTextFormat.number(totalSimStock),
                                        style = MaterialTheme.typography.headlineLarge,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "كرت",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.textMuted,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                                Text(
                                    text = ArabicTextFormat.simStockSummary(sim1Stock, sim2Stock),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ext.brandOrange,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Recessed3D(
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            tag = "inv_move_cards_btn",
                            onClick = { onNavigateSubRoute(AppRoute.MoveCards) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = AlKamelIcons.MoveCards,
                                    contentDescription = null,
                                    tint = AlkamelColors.BrandOrangeBright,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "نقل",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 2-Column 3D Bento Management Row (Categories / Prefixes)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlkamelDimens.GridSpacing)
                ) {
                    FeatureActionCard(
                        title = "الفئات",
                        subtitle = "${ArabicTextFormat.number(categories.size)} فئة",
                        icon = AlKamelIcons.Categories,
                        accentColor = AlkamelColors.BrandOrangeBright,
                        onClick = { onNavigateSubRoute(AppRoute.Categories) },
                        modifier = Modifier.weight(1f),
                        tag = "inv_categories_btn"
                    )
                    FeatureActionCard(
                        title = "البادئات",
                        subtitle = "توجيه تلقائي",
                        icon = AlKamelIcons.Prefixes,
                        accentColor = AlkamelColors.BrandBlueBright,
                        onClick = { onNavigateSubRoute(AppRoute.CategoryPrefixes) },
                        modifier = Modifier.weight(1f),
                        tag = "inv_prefixes_btn"
                    )
                }
            }

            // Crimson Low Stock Alerts Card (when thresholds exist or low stock detected)
            if (lowCount > 0) {
                item {
                    Surface3D(
                        cornerRadius = 18.dp,
                        accentRightBarColor = AlkamelColors.BrandRed,
                        enableTilt = true,
                        maxTiltAngle = 8f,
                        contentPadding = PaddingValues(14.dp),
                        tag = "inv_stock_alerts_btn",
                        onClick = { onNavigateSubRoute(AppRoute.StockAlerts) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AlkamelColors.BrandRed.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AlKamelIcons.StockAlert,
                                    contentDescription = null,
                                    tint = AlkamelColors.BrandRed,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "تنبيهات انخفاض المخزون",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "يوجد ${ArabicTextFormat.number(lowCount)} فئة وصلت للحد الأدنى",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AlkamelColors.BrandRed,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            AlKamelBadge(
                                label = ArabicTextFormat.number(lowCount),
                                tone = BadgeTone.DANGER,
                                showDot = false
                            )
                        }
                    }
                }
            }

            if (categories.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Categories,
                        title = "لا توجد فئات في ${ArabicTextFormat.simLabel(selectedSim)}",
                        description = "أنشئ فئة كروت أولاً ثم ابدأ بإضافة أرقام الكروت.",
                        actionLabel = "إدارة الفئات",
                        onAction = { onNavigateSubRoute(AppRoute.Categories) }
                    )
                }
            } else {
                item {
                    SectionHeader(
                        title = "فئات الكروت (${ArabicTextFormat.number(categories.size)})",
                        actionLabel = if (cardsInCategory.isNotEmpty()) "سحب كمية" else null,
                        onAction = { showRemoveFirstSheet = true }
                    )
                }

                items(categories, key = { "cat_${selectedSim}_$it" }) { amount ->
                    val count = categoryCounts[amount] ?: 0
                    val isSelected = amount == activeCategory
                    val threshold = StockNotification.getThreshold(context, amount, selectedSim)
                    val isLow = threshold > 0 && count <= threshold
                    val ratio = (count.toFloat() / maxCategoryCount.toFloat()).coerceIn(0.06f, 1f)
                    BentoDenominationCard3D(
                        amount = amount,
                        count = count,
                        fillRatio = if (count > 0) ratio else 0f,
                        isSelected = isSelected,
                        isLow = isLow,
                        onSelectCategory = {
                            selectedCategory = amount
                            selectedCards = emptySet()
                        },
                        onQuickSendCard = {
                            onOpenQuickSend(amount, selectedSim)
                        }
                    )
                }

                item {
                    SectionHeader(
                        title = "كروت فئة ${ArabicTextFormat.riyal(activeCategory)} (${ArabicTextFormat.number(filteredCards.size)})"
                    )
                }

                if (selectedCards.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(AlkamelDimens.CardCornerMedium),
                            color = ext.dangerContainer,
                            border = BorderStroke(1.dp, ext.dangerStroke),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AlKamelSpacing.md, vertical = AlKamelSpacing.xs),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "تم تحديد ${ArabicTextFormat.number(selectedCards.size)} كرت",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ext.danger
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                                    AlKamelOutlinedButton(
                                        text = "إلغاء",
                                        onClick = { selectedCards = emptySet() },
                                        tag = "inv_clear_selection"
                                    )
                                    AlKamelDangerButton(
                                        text = "حذف المحدد",
                                        icon = AlKamelIcons.Delete,
                                        onClick = { showBulkDeleteConfirm = true },
                                        tag = "inv_delete_selected_btn"
                                    )
                                }
                            }
                        }
                    }
                }

                if (filteredCards.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Card,
                            title = if (cardsInCategory.isEmpty()) "لا توجد كروت في فئة ${ArabicTextFormat.riyal(activeCategory)}" else "لا توجد كروت مطابقة للبحث",
                            description = if (cardsInCategory.isEmpty()) "اضغط «إضافة كروت» لاستيراد ملف PDF أو نصي أو إدخال الأرقام يدوياً." else "جرّب جزءاً آخر من رقم الكرت.",
                            actionLabel = if (cardsInCategory.isEmpty()) "إضافة كروت الآن" else null,
                            onAction = if (cardsInCategory.isEmpty()) ({ onNavigateSubRoute(AppRoute.AddCards) }) else null
                        )
                    }
                } else {
                    items(filteredCards.take(150), key = { "${selectedSim}_${activeCategory}_$it" }) { card ->
                        val isChecked = card in selectedCards
                        Surface3D(
                            cornerRadius = 16.dp,
                            accentBorderColor = if (isChecked) AlkamelColors.BrandBlueBright else null,
                            elevation = 4.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = {
                                selectedCards = if (isChecked) selectedCards - card else selectedCards + card
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selectedCards = if (checked) selectedCards + card else selectedCards - card
                                    }
                                )
                                Spacer(modifier = Modifier.width(AlKamelSpacing.xxs))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ArabicTextFormat.ltr(card),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "فئة ${ArabicTextFormat.riyal(activeCategory)} • ${ArabicTextFormat.simLabel(selectedSim)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.textMuted
                                    )
                                }
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Copy,
                                    contentDescription = "نسخ رقم الكرت",
                                    onClick = { copyCard(card) }
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Delete,
                                    contentDescription = "حذف الكرت",
                                    tint = ext.brandRed,
                                    containerColor = ext.dangerContainer,
                                    onClick = { pendingSingleDelete = card }
                                )
                            }
                        }
                    }
                    if (filteredCards.size > 150) {
                        item {
                            AlKamelBadge(
                                label = "يتم عرض أول 150 كرت من أصل ${ArabicTextFormat.number(filteredCards.size)} — استخدم البحث للوصول السريع",
                                tone = BadgeTone.INFO,
                                showDot = false
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    pendingSingleDelete?.let { cardToDelete ->
        AlKamelConfirmDialog(
            title = "حذف كرت من المخزون",
            message = "هل تريد حذف الكرت ${ArabicTextFormat.ltr(cardToDelete)} من فئة ${ArabicTextFormat.riyal(activeCategory)} (${ArabicTextFormat.simLabel(selectedSim)})؟",
            confirmLabel = "حذف الكرت",
            isDestructive = true,
            onConfirm = {
                val ok = CardStore.deleteCard(context, activeCategory, cardToDelete, selectedSim)
                pendingSingleDelete = null
                selectedCards = selectedCards - cardToDelete
                refreshKey++
                onDataChanged()
                Toast.makeText(context, if (ok) "تم حذف الكرت من المخزون" else "تعذر حذف الكرت", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingSingleDelete = null }
        )
    }

    if (showBulkDeleteConfirm) {
        AlKamelConfirmDialog(
            title = "حذف الكروت المحددة",
            message = "سيتم حذف ${ArabicTextFormat.number(selectedCards.size)} كرت من فئة ${ArabicTextFormat.riyal(activeCategory)} نهائياً.",
            confirmLabel = "حذف المحدد",
            isDestructive = true,
            onConfirm = {
                val deleted = CardStore.deleteCards(context, activeCategory, selectedCards, selectedSim)
                showBulkDeleteConfirm = false
                selectedCards = emptySet()
                refreshKey++
                onDataChanged()
                Toast.makeText(context, "تم حذف $deleted كرت بنجاح", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showBulkDeleteConfirm = false }
        )
    }

    if (showRemoveFirstSheet && activeCategory > 0) {
        AlKamelBottomSheet(
            title = "سحب كمية من بداية المخزون",
            subtitle = "فئة ${ArabicTextFormat.riyal(activeCategory)} • المتاح حالياً ${ArabicTextFormat.number(cardsInCategory.size)} كرت",
            onDismiss = { showRemoveFirstSheet = false }
        ) {
            AlKamelTextField(
                value = removeQuantityText,
                onValueChange = { removeQuantityText = it.filter(Char::isDigit) },
                label = "عدد الكروت المراد سحبها",
                placeholder = "مثال: 5",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                tag = "inv_remove_qty_input"
            )
            AlKamelDangerButton(
                text = "سحب وحذف من المخزون",
                icon = AlKamelIcons.Delete,
                modifier = Modifier.fillMaxWidth(),
                tag = "inv_remove_qty_confirm",
                onClick = {
                    val qty = removeQuantityText.toIntOrNull() ?: 0
                    if (qty <= 0) {
                        Toast.makeText(context, "أدخل عدداً صحيحاً أكبر من صفر", Toast.LENGTH_SHORT).show()
                    } else {
                        val removed = CardStore.removeFirstCards(context, activeCategory, qty, selectedSim)
                        removeQuantityText = ""
                        showRemoveFirstSheet = false
                        refreshKey++
                        onDataChanged()
                        Toast.makeText(context, "تم سحب $removed كرت من بداية المخزون", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }
}

/**
 * 3D Denomination Card matching HTML Screen 2:
 * Beveled Surface3D with 4.dp colored right accent bar, denomination pill, bold real stock count,
 * 3D Royal Blue «إرسال كرت» CTA, and recessed 3D stock fill track.
 */
@Composable
private fun BentoDenominationCard3D(
    amount: Int,
    count: Int,
    fillRatio: Float,
    isSelected: Boolean,
    isLow: Boolean,
    onSelectCategory: () -> Unit,
    onQuickSendCard: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val badgeAccent = when {
        isLow -> ext.brandRed
        amount <= 100 -> ext.brandRed
        amount <= 200 -> ext.brandOrange
        amount <= 300 -> ext.brandBlue
        amount <= 500 -> ext.brandRed
        else -> ext.brandOrange
    }
    val progressBrush = when (badgeAccent) {
        ext.brandBlue -> AlkamelColors.RoyalBlue3DGradient
        ext.brandOrange -> AlkamelColors.OrangeRed3DGradient
        else -> Brush.horizontalGradient(listOf(AlkamelColors.BrandRed, AlkamelColors.BrandOrangeBright))
    }

    Surface3D(
        cornerRadius = 22.dp,
        accentBorderColor = if (isSelected) ext.brandBlue else null,
        accentRightBarColor = badgeAccent,
        enableTilt = true,
        maxTiltAngle = 9f,
        elevation = 8.dp,
        contentPadding = PaddingValues(14.dp),
        onClick = onSelectCategory,
        tag = "inv_category_strip_$amount"
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = badgeAccent.copy(alpha = if (ext.isDark) 0.18f else 0.12f),
                        border = BorderStroke(1.dp, badgeAccent.copy(alpha = if (ext.isDark) 0.36f else 0.48f))
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = ArabicTextFormat.number(amount),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = badgeAccent
                            )
                            Text(
                                text = "ريال",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeAccent
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "${ArabicTextFormat.number(count)} كرت",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                isLow -> "مخزون منخفض • يحتاج تعبئة"
                                isSelected -> "محددة للعرض • متاح للإرسال"
                                else -> "متاح للإرسال التلقائي"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLow) ext.brandRed else ext.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                GradientButton3D(
                    text = "إرسال كرت",
                    icon = AlKamelIcons.Send,
                    variant = Button3DVariant.ROYAL_BLUE,
                    cornerRadius = 14.dp,
                    minHeight = 40.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    tag = "inv_quick_send_$amount",
                    onClick = onQuickSendCard
                )
            }

            // Recessed 3D Progress Bar matching HTML `.recessed-3d h-2.5`
            Recessed3D(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                cornerRadius = 99.dp,
                contentPadding = PaddingValues(1.5.dp)
            ) {
                if (fillRatio > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fillRatio)
                            .height(7.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(progressBrush)
                    )
                }
            }
        }
    }
}
