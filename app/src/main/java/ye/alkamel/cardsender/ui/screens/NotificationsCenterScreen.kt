package ye.alkamel.cardsender.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ye.alkamel.cardsender.AppNotificationCenter
import ye.alkamel.cardsender.AppNotificationItem
import ye.alkamel.cardsender.NotificationCategory
import ye.alkamel.cardsender.NotificationTarget
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private data class NotificationFilterTab(
    val category: NotificationCategory?,
    val label: String,
    val tag: String
)

private val filterTabs = listOf(
    NotificationFilterTab(null, "الكل", "notif_filter_all"),
    NotificationFilterTab(NotificationCategory.SEND_ERRORS, "أخطاء الإرسال", "notif_filter_errors"),
    NotificationFilterTab(NotificationCategory.UNRECOGNIZED_TRANSFERS, "حوالات غير مفهومة", "notif_filter_transfers"),
    NotificationFilterTab(NotificationCategory.LOANS, "السلف", "notif_filter_loans"),
    NotificationFilterTab(NotificationCategory.REWARDS, "المكافآت", "notif_filter_rewards"),
    NotificationFilterTab(NotificationCategory.CONTESTS, "المسابقة", "notif_filter_contests"),
    NotificationFilterTab(NotificationCategory.LOW_STOCK, "المخزون", "notif_filter_stock")
)

private fun targetToRoute(target: NotificationTarget): AppRoute = when (target) {
    NotificationTarget.LOANS -> AppRoute.Loans
    NotificationTarget.REWARDS -> AppRoute.CollectAndWin
    NotificationTarget.CONTESTS -> AppRoute.Contests
    NotificationTarget.SMS_REVIEW -> AppRoute.SmsReview
    NotificationTarget.AUTO_WALLETS -> AppRoute.AutoWallets
    NotificationTarget.STOCK_ALERTS -> AppRoute.StockAlerts
    NotificationTarget.OPERATIONS -> AppRoute.Operations
}

@Composable
fun NotificationsCenterScreen(
    onBack: () -> Unit,
    onNavigateTarget: (AppRoute) -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf<NotificationCategory?>(null) }

    val allItems = remember(refreshKey) { AppNotificationCenter.loadAll(context) }
    val unreadTotal = remember(allItems) { allItems.count { !it.isRead } }
    val filteredItems = remember(allItems, selectedCategory) {
        if (selectedCategory == null) allItems else allItems.filter { it.category == selectedCategory }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("notifications_center_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "الإشعارات والتنبيهات",
            subtitle = if (unreadTotal > 0) {
                "${ArabicTextFormat.number(unreadTotal)} إشعار غير مقروء • ${ArabicTextFormat.number(allItems.size)} إجمالي"
            } else {
                "جميع الإشعارات مقروءة"
            },
            onBack = onBack,
            actions = {
                if (unreadTotal > 0) {
                    Surface(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .heightIn(min = 48.dp)
                            .testTag("notifications_mark_all_read_btn")
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                AppNotificationCenter.markAllRead(context, allItems.map { it.id })
                                refreshKey++
                                onDataChanged()
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = ext.brandBlue.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, ext.brandBlue.copy(alpha = 0.40f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DoneAll,
                                contentDescription = "تحديد الكل كمقروء",
                                tint = ext.brandBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "قراءة الكل",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ext.brandBlue
                            )
                        }
                    }
                }
            }
        )

        // Category Filter Chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = AlKamelSpacing.screenHorizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filterTabs, key = { it.tag }) { tab ->
                val isSelected = selectedCategory == tab.category
                val count = if (tab.category == null) {
                    allItems.count { !it.isRead }
                } else {
                    allItems.count { it.category == tab.category && !it.isRead }
                }
                val accent = when (tab.category) {
                    NotificationCategory.SEND_ERRORS,
                    NotificationCategory.LOW_STOCK -> ext.brandRed
                    NotificationCategory.LOANS,
                    NotificationCategory.REWARDS,
                    NotificationCategory.CONTESTS -> ext.brandOrange
                    else -> ext.brandBlue
                }
                val chipShape = RoundedCornerShape(14.dp)

                Surface(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(tab.tag)
                        .clip(chipShape)
                        .clickable { selectedCategory = tab.category },
                    shape = chipShape,
                    color = if (isSelected) accent else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) Color.White.copy(alpha = 0.25f) else if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                        if (count > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (isSelected) Color.White.copy(alpha = 0.24f) else accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ArabicTextFormat.number(count),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    fontWeight = FontWeight.Black,
                                    color = if (isSelected) Color.White else accent
                                )
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("notifications_list"),
            contentPadding = PaddingValues(
                horizontal = AlKamelSpacing.screenHorizontal,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filteredItems.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Notifications,
                        title = "لا توجد إشعارات حالياً",
                        description = if (selectedCategory == null) {
                            "ستظهر هنا تنبيهات السلف، المكافآت، الحوالات غير المفهومة، أخطاء الإرسال، ونقص المخزون فور حدوثها."
                        } else {
                            "لا توجد إشعارات ضمن قسم «${selectedCategory?.labelAr}» حالياً."
                        }
                    )
                }
            } else {
                items(filteredItems, key = { it.id }) { item ->
                    NotificationItemCard(
                        item = item,
                        onClick = {
                            AppNotificationCenter.markRead(context, item.id)
                            refreshKey++
                            onDataChanged()
                            onNavigateTarget(targetToRoute(item.target))
                        }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun NotificationItemCard(
    item: AppNotificationItem,
    onClick: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val accent: Color
    val icon: ImageVector
    val badgeTone: BadgeTone

    when (item.category) {
        NotificationCategory.SEND_ERRORS -> {
            accent = AlkamelColors.BrandRed
            icon = AlKamelIcons.Error
            badgeTone = BadgeTone.DANGER
        }
        NotificationCategory.UNRECOGNIZED_TRANSFERS -> {
            accent = AlkamelColors.BrandBlueBright
            icon = AlKamelIcons.SmsArchive
            badgeTone = BadgeTone.INFO
        }
        NotificationCategory.LOANS -> {
            accent = if (item.isUrgent) AlkamelColors.BrandOrangeBright else ext.success
            icon = AlKamelIcons.Loans
            badgeTone = if (item.isUrgent) BadgeTone.WARNING else BadgeTone.SUCCESS
        }
        NotificationCategory.REWARDS -> {
            accent = AlkamelColors.BrandOrangeBright
            icon = AlKamelIcons.Rewards
            badgeTone = if (item.isUrgent) BadgeTone.WARNING else BadgeTone.SUCCESS
        }
        NotificationCategory.CONTESTS -> {
            accent = if (item.isUrgent) AlkamelColors.BrandRed else AlkamelColors.BrandOrangeBright
            icon = AlKamelIcons.Contest
            badgeTone = if (item.isUrgent) BadgeTone.WARNING else BadgeTone.GOLD
        }
        NotificationCategory.LOW_STOCK -> {
            accent = AlkamelColors.BrandRed
            icon = AlKamelIcons.StockAlert
            badgeTone = BadgeTone.DANGER
        }
    }

    val shape = RoundedCornerShape(AlKamelRadius.lg)
    val cardBg = if (!item.isRead) ext.surfaceElevated else MaterialTheme.colorScheme.surface
    val borderColor = if (!item.isRead) accent.copy(alpha = 0.45f) else ext.cardBorder

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notification_item_${item.id}")
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = cardBg,
        border = BorderStroke(if (!item.isRead) 1.3.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = item.category.labelAr,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!item.isRead) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (!item.isRead) FontWeight.Black else FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    AlKamelBadge(
                        label = item.badgeLabel,
                        tone = badgeTone
                    )
                }

                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.category.labelAr,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                    if (item.time.isNotBlank()) {
                        Text(
                            text = ArabicTextFormat.ltr(item.time),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.textMuted
                        )
                    }
                }
            }

            Icon(
                imageVector = AlKamelIcons.Chevron,
                contentDescription = "فتح القسم المرتبط",
                tint = ext.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
