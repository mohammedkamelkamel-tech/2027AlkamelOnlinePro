package ye.alkamel.cardsender.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.PendingSale
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Interactive Queue Details bottom sheet opened from the «حوالات الطابور» tile in [OperationsScreen].
 * Works cleanly both when the queue is empty (`0`) and when active / review items exist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueDetailsSheet(
    queue: List<PendingSale>,
    servicesEnabled: Boolean,
    reviewOpsCount: Int,
    isScanningInbox: Boolean,
    onDismiss: () -> Unit,
    onRunQueueNow: () -> Unit,
    onRecoverInboxSms: () -> Unit,
    onOpenSmsReview: () -> Unit,
    onRetryItem: (PendingSale) -> Unit,
    onAllowItem: (PendingSale) -> Unit,
    onDeleteItem: (PendingSale) -> Unit
) {
    val ext = AlKamelTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val processingCount = queue.count { it.state == "PROCESSING" }
    val waitingCount = queue.count { it.state == "QUEUED" || it.state == "RETRYABLE" }
    val reviewCount = queue.count { it.state == "REVIEW" }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AlkamelDimens.ScreenPadding)
                .padding(bottom = AlKamelSpacing.lg)
                .testTag("ops_queue_details_sheet"),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                (if (reviewCount > 0) ext.brandRed else ext.brandOrange)
                                    .copy(alpha = if (ext.isDark) 0.18f else 0.12f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Queue,
                            contentDescription = null,
                            tint = if (reviewCount > 0) ext.brandRed else ext.brandOrange,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "تفاصيل طابور الحوالات",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (servicesEnabled) "محرك الإرسال التلقائي نشط ويعالج بالتسلسل"
                            else "وضع الصيانة مفعّل — الحوالات تُحفظ مؤقتاً في الطابور",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                }
                AlKamelBadge(
                    label = if (servicesEnabled) "نشط" else "صيانة",
                    tone = if (servicesEnabled) BadgeTone.SUCCESS else BadgeTone.DANGER
                )
            }

            // 4-Metric KPI Breakdown Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
            ) {
                QueueKpiChip(
                    label = "إجمالي الطابور",
                    value = ArabicTextFormat.number(queue.size),
                    accentColor = ext.brandBlue,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("queue_sheet_total_count")
                )
                QueueKpiChip(
                    label = "قيد الإرسال",
                    value = ArabicTextFormat.number(processingCount),
                    accentColor = ext.success,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
            ) {
                QueueKpiChip(
                    label = "انتظار / إعادة",
                    value = ArabicTextFormat.number(waitingCount),
                    accentColor = ext.brandOrange,
                    modifier = Modifier.weight(1f)
                )
                QueueKpiChip(
                    label = "مراجعة الطابور",
                    value = ArabicTextFormat.number(reviewCount),
                    accentColor = if (reviewCount > 0) ext.brandRed else ext.textMuted,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("queue_sheet_review_count")
                )
            }

            // Active Items OR Clear Empty State
            if (queue.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("queue_sheet_empty_state"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (ext.isDark) 0.45f else 0.55f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AlKamelSpacing.md),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Success,
                            contentDescription = null,
                            tint = ext.success,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "الطابور فارغ حالياً",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (reviewOpsCount > 0) {
                                "لا توجد حوالات معلّقة في الطابور حالياً، لكن توجد ${ArabicTextFormat.number(reviewOpsCount)} حالة مراجعة/خطأ في سجل مراجعة الرسائل يمكنك فحصها وإعادة إرسالها."
                            } else {
                                "تمت معالجة جميع الحوالات الواردة ولا توجد عمليات متأخرة أو موقوفة حالياً. إذا شعرت أن رسالة لم تُقرأ، اضغط «فحص واسترداد رسائل الوارد» أدناه."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.textMuted
                        )
                    }
                }
            } else {
                Text(
                    text = "الحوالات الموجودة في الطابور (${ArabicTextFormat.number(queue.size)})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                ) {
                    queue.forEach { item ->
                        val tone = when (item.state) {
                            "REVIEW" -> BadgeTone.DANGER
                            "PROCESSING" -> BadgeTone.INFO
                            else -> BadgeTone.WARNING
                        }
                        val stateAr = when (item.state) {
                            "REVIEW" -> "بحاجة لمراجعة"
                            "PROCESSING" -> "قيد الإرسال"
                            "RETRYABLE" -> "جاهز للإعادة"
                            else -> "في الانتظار"
                        }
                        AlKamelCard(
                            modifier = Modifier.testTag("queue_sheet_item_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${ArabicTextFormat.riyal(item.amount)} • ${ArabicTextFormat.ltr(item.phone)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ArabicTextFormat.ltr(item.time)} • ${ArabicTextFormat.simLabel(item.sim)}" +
                                            if (item.smsAttempt > 0) " • محاولة ${ArabicTextFormat.number(item.smsAttempt)}" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.textMuted
                                    )
                                    if (item.allocatedCard.isNotBlank()) {
                                        Text(
                                            text = "كرت محجوز: ${ArabicTextFormat.ltr(item.allocatedCard)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ext.success
                                        )
                                    }
                                }
                                AlKamelBadge(label = stateAr, tone = tone)
                            }
                            if (item.error.isNotBlank()) {
                                Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                                Text(
                                    text = item.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (item.state == "RETRYABLE") ext.brandOrange else ext.danger
                                )
                            }
                            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                            ) {
                                if (item.state == "REVIEW" || item.state == "PROCESSING" || item.state == "RETRYABLE") {
                                    AlKamelSecondaryButton(
                                        text = if (item.allocatedCard.isNotBlank()) "إعادة إرسال الكرت" else "إعادة المحاولة",
                                        icon = AlKamelIcons.Refresh,
                                        modifier = Modifier.weight(1f),
                                        tag = "queue_sheet_retry_${item.id}",
                                        onClick = { onRetryItem(item) }
                                    )
                                } else if (!servicesEnabled && !item.allowed) {
                                    AlKamelPrimaryButton(
                                        text = "السماح بالإرسال",
                                        modifier = Modifier.weight(1f),
                                        tag = "queue_sheet_allow_${item.id}",
                                        onClick = { onAllowItem(item) }
                                    )
                                }
                                AlKamelOutlinedButton(
                                    text = "إزالة",
                                    icon = AlKamelIcons.Delete,
                                    tag = "queue_sheet_delete_${item.id}",
                                    onClick = { onDeleteItem(item) }
                                )
                            }
                        }
                    }
                }
            }

            // Quick Actions (always accessible even when queue == 0)
            Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
            AlKamelPrimaryButton(
                text = "تشغيل الطابور الآن",
                icon = AlKamelIcons.Refresh,
                modifier = Modifier.fillMaxWidth(),
                tag = "queue_sheet_run_now_btn",
                onClick = onRunQueueNow
            )
            AlKamelSecondaryButton(
                text = if (isScanningInbox) "جاري فحص صندوق الوارد..." else "فحص واسترداد رسائل الوارد",
                icon = AlKamelIcons.Search,
                enabled = !isScanningInbox,
                modifier = Modifier.fillMaxWidth(),
                tag = "queue_sheet_recover_inbox_btn",
                onClick = onRecoverInboxSms
            )
            AlKamelOutlinedButton(
                text = if (reviewOpsCount > 0) {
                    "فتح شاشة مراجعة الرسائل (${ArabicTextFormat.number(reviewOpsCount)})"
                } else {
                    "فتح شاشة مراجعة الرسائل"
                },
                icon = AlKamelIcons.Warning,
                modifier = Modifier.fillMaxWidth(),
                tag = "queue_sheet_open_review_btn",
                onClick = onOpenSmsReview
            )
        }
    }
}

@Composable
private fun QueueKpiChip(
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = accentColor.copy(alpha = if (ext.isDark) 0.14f else 0.09f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}
