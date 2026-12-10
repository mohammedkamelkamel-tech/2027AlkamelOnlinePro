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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.LastExportedPdfRecord
import ye.alkamel.cardsender.SalesReportPdfManager
import ye.alkamel.cardsender.SalesReportSnapshot
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.Button3DVariant
import ye.alkamel.cardsender.ui.components.GradientButton3D
import ye.alkamel.cardsender.ui.components.Recessed3D
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import java.util.Locale

enum class SalesReportTab {
    PREVIEW,
    LAST_DOWNLOAD
}

/**
 * Tactile 2-tab switcher («عرض» | «آخر تنزيل») matching the AlKamel 3D surface design.
 */
@Composable
fun SalesReportTabsBar(
    selectedTab: SalesReportTab,
    hasLastDownload: Boolean,
    onSelectTab: (SalesReportTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Recessed3D(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sales_report_tabs_bar"),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ReportTabPill(
                label = "عرض",
                icon = Icons.Rounded.Visibility,
                selected = selectedTab == SalesReportTab.PREVIEW,
                showIndicatorDot = false,
                tag = "report_tab_preview",
                onClick = { onSelectTab(SalesReportTab.PREVIEW) },
                modifier = Modifier.weight(1f)
            )
            ReportTabPill(
                label = "آخر تنزيل",
                icon = Icons.Rounded.DownloadDone,
                selected = selectedTab == SalesReportTab.LAST_DOWNLOAD,
                showIndicatorDot = hasLastDownload && selectedTab != SalesReportTab.LAST_DOWNLOAD,
                tag = "report_tab_last_download",
                onClick = { onSelectTab(SalesReportTab.LAST_DOWNLOAD) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ReportTabPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    showIndicatorDot: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(tag)
            .then(
                if (selected) {
                    Modifier
                        .shadow(
                            elevation = 8.dp,
                            shape = shape,
                            ambientColor = AlkamelColors.BrandBlue.copy(alpha = 0.42f),
                            spotColor = AlkamelColors.BrandBlueBright.copy(alpha = 0.45f)
                        )
                        .clip(shape)
                        .background(AlkamelColors.BlueHeroGradient)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), shape)
                } else {
                    Modifier
                        .clip(shape)
                        .background(Color.Transparent)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) Color.White else if (ext.isDark) ext.textMuted else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (selected) Color.White else if (ext.isDark) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showIndicatorDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ext.success)
                )
            }
        }
    }
}

/**
 * Formatted RTL Preview Card inside the «عرض» tab showing the exact layout and numbers
 * exported into the Arabic PDF report + primary «تصدير PDF» button.
 */
@Composable
fun SalesReportPreviewDocumentCard(
    snapshot: SalesReportSnapshot,
    isExporting: Boolean,
    exportStatusMessage: String?,
    exportStatusIsError: Boolean,
    onExportPdf: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    val docShape = RoundedCornerShape(22.dp)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_preview_card"),
        shape = docShape,
        color = ext.surfaceElevated,
        border = BorderStroke(1.dp, if (ext.isDark) ext.cardBorder else ext.cardBorderStrong),
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Branded Document Header Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AlkamelColors.BlueHeroGradient)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureAsPdf,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "شبكة الكامل - تقرير المبيعات التفصيلي",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "الفترة: ${snapshot.periodDisplay}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.90f),
                            modifier = Modifier.weight(1f)
                        )
                        AlKamelBadge(
                            label = snapshot.simLabel,
                            tone = BadgeTone.GOLD,
                            showDot = false
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Statistical Summary Block (4 Core Metrics)
                Text(
                    text = "الملخص الإحصائي",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, ext.cardBorder.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        PreviewSummaryRow(
                            label = "عدد العمليات في الفترة",
                            value = "${ArabicTextFormat.number(snapshot.operationsCount)} عملية"
                        )
                        HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.45f))
                        PreviewSummaryRow(
                            label = "إجمالي المبيعات",
                            value = ArabicTextFormat.riyal(snapshot.totalSales),
                            valueColor = ext.brandOrange
                        )
                        HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.45f))
                        PreviewSummaryRow(
                            label = "إجمالي تحويلات المحافظ الناجحة",
                            value = String.format(Locale.US, "%,.0f ريال", snapshot.walletTransfersTotal),
                            valueColor = ext.brandBlue
                        )
                        HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.45f))
                        PreviewSummaryRow(
                            label = "مشتركو المحافظ / السلف النشطة",
                            value = "${ArabicTextFormat.number(snapshot.walletSubscribersCount)} / ${ArabicTextFormat.number(snapshot.activeLoansCount)}"
                        )
                    }
                }

                // Category Breakdown RTL Table
                Text(
                    text = "جدول تفصيل المبيعات حسب الفئة",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, ext.cardBorder.copy(alpha = 0.75f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("report_preview_category_table")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Table Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ext.brandBlue.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "الفئة",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = ext.brandBlue,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "عدد الكروت",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = ext.brandBlue,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(0.9f)
                            )
                            Text(
                                text = "الإجمالي",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = ext.brandBlue,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1.1f)
                            )
                        }

                        if (snapshot.categoryBreakdown.isEmpty()) {
                            Text(
                                text = "لا توجد مبيعات في هذه الفترة؛ يمكنك تصدير التقرير أو تعديل نطاق التاريخ.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.textMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        } else {
                            snapshot.categoryBreakdown.forEachIndexed { idx, (amount, count, sum) ->
                                HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.45f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (idx % 2 == 1) ext.cardBorder.copy(alpha = 0.10f)
                                            else Color.Transparent
                                        )
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                        .testTag("report_preview_cat_row_$amount"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "فئة ${ArabicTextFormat.riyal(amount)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${ArabicTextFormat.number(count)} كرت",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(0.9f)
                                    )
                                    Text(
                                        text = ArabicTextFormat.riyal(sum),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ext.brandOrange,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(1.1f)
                                    )
                                }
                            }

                            // Grand Total Row
                            HorizontalDivider(color = ext.brandOrange.copy(alpha = 0.45f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ext.brandOrange.copy(alpha = 0.12f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "الإجمالي الكلي",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${ArabicTextFormat.number(snapshot.operationsCount)} كرت",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.weight(0.9f)
                                )
                                Text(
                                    text = ArabicTextFormat.riyal(snapshot.totalSales),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Black,
                                    color = ext.brandOrange,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1.1f)
                                )
                            }
                        }
                    }
                }

                // Optional Export Feedback Banner
                if (!exportStatusMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (exportStatusIsError) ext.dangerContainer else ext.successContainer,
                        border = BorderStroke(1.dp, if (exportStatusIsError) ext.dangerStroke else ext.successStroke),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("report_export_status_banner")
                    ) {
                        Text(
                            text = exportStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (exportStatusIsError) ext.danger else ext.success,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }

                // Primary Export PDF CTA (Generates Arabic RTL PDF + Auto-Opens)
                if (isExporting) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ext.brandBlue.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ext.brandBlue.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = ext.brandBlue
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "جاري إنشاء وحفظ ملف PDF العربي…",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = ext.brandBlue
                            )
                        }
                    }
                } else {
                    GradientButton3D(
                        text = "تصدير PDF وفتحه تلقائياً",
                        icon = Icons.Rounded.PictureAsPdf,
                        variant = Button3DVariant.ORANGE_RED,
                        cornerRadius = 16.dp,
                        minHeight = 52.dp,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "report_export_pdf_btn",
                        onClick = onExportPdf
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewSummaryRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

/**
 * «آخر تنزيل» Tab content showing persisted metadata of the most recent exported PDF
 * and actions: «فتح الملف», «مشاركة», and «إعادة التصدير».
 */
@Composable
fun SalesReportLastDownloadSection(
    record: LastExportedPdfRecord?,
    isExporting: Boolean,
    exportStatusMessage: String?,
    exportStatusIsError: Boolean,
    onOpenFile: (LastExportedPdfRecord) -> Unit,
    onShareFile: (LastExportedPdfRecord) -> Unit,
    onReExport: () -> Unit,
    onSwitchToPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors

    if (record == null) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .testTag("report_last_download_empty"),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            AlKamelEmptyState(
                icon = Icons.Rounded.PictureAsPdf,
                title = "لم يتم تصدير أي ملف PDF بعد",
                description = "عند تصدير «تقرير المبيعات التفصيلي» بصيغة PDF سيُحفظ هنا آخر ملف تم تنزيله مع إمكانية فتحه أو مشاركته أو إعادة تصديره في أي وقت.",
                actionLabel = if (isExporting) "جاري التصدير…" else "تصدير التقرير الحالي الآن",
                onAction = { if (!isExporting) onReExport() }
            )
            AlKamelOutlinedButton(
                text = "العودة إلى تبويب «عرض»",
                icon = Icons.Rounded.Visibility,
                modifier = Modifier.fillMaxWidth(),
                tag = "report_empty_back_preview_btn",
                onClick = onSwitchToPreview
            )
        }
        return
    }

    val fileAvailable = record.fileExists() || !record.publicUriString.isNullOrBlank()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_last_download_card"),
        verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
    ) {
        AlKamelCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(AlkamelColors.BrandOrangeBright, AlkamelColors.BrandRed)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureAsPdf,
                        contentDescription = "ملف PDF",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "آخر ملف PDF تم تصديره",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = ext.textMuted
                    )
                    Text(
                        text = ArabicTextFormat.ltr(record.fileName),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("report_last_file_name")
                    )
                }
                AlKamelBadge(
                    label = if (fileAvailable) "جاهز" else "يحتاج إعادة تصدير",
                    tone = if (fileAvailable) BadgeTone.SUCCESS else BadgeTone.WARNING,
                    showDot = false
                )
            }

            Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
            HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.55f))
            Spacer(modifier = Modifier.height(4.dp))

            LastDownloadDetailRow(
                label = "مجلد الحفظ / المسار",
                value = record.displayFolder,
                valueTag = "report_last_file_folder"
            )
            HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.4f))
            LastDownloadDetailRow(
                label = "حجم الملف",
                value = ArabicTextFormat.ltr(SalesReportPdfManager.formatFileSize(record.sizeBytes)),
                valueColor = ext.brandBlue,
                valueTag = "report_last_file_size"
            )
            HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.4f))
            LastDownloadDetailRow(
                label = "تاريخ ووقت التصدير",
                value = ArabicTextFormat.ltr(record.exportedAtFormatted),
                valueTag = "report_last_exported_at"
            )
            if (record.periodLabel.isNotBlank()) {
                HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.4f))
                LastDownloadDetailRow(
                    label = "فترة التقرير المحفوظ",
                    value = "${record.periodLabel} (${record.simLabel})"
                )
            }
            if (record.filePath.isNotBlank()) {
                HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = ext.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = ArabicTextFormat.ltr(record.filePath),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (!exportStatusMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (exportStatusIsError) ext.dangerContainer else ext.successContainer,
                border = BorderStroke(1.dp, if (exportStatusIsError) ext.dangerStroke else ext.successStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = exportStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (exportStatusIsError) ext.danger else ext.success,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }

        // Primary Actions: فتح الملف | مشاركة | إعادة التصدير
        GradientButton3D(
            text = "فتح الملف",
            icon = Icons.Rounded.OpenInNew,
            variant = Button3DVariant.ROYAL_BLUE,
            cornerRadius = 16.dp,
            minHeight = 52.dp,
            enabled = fileAvailable && !isExporting,
            modifier = Modifier.fillMaxWidth(),
            tag = "report_last_open_btn",
            onClick = { onOpenFile(record) }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
        ) {
            AlKamelSecondaryButton(
                text = "مشاركة",
                icon = AlKamelIcons.Share,
                modifier = Modifier.weight(1f),
                enabled = fileAvailable && !isExporting,
                tag = "report_last_share_btn",
                onClick = { onShareFile(record) }
            )
            AlKamelOutlinedButton(
                text = if (isExporting) "جاري التصدير…" else "إعادة التصدير",
                icon = AlKamelIcons.Refresh,
                modifier = Modifier.weight(1f),
                enabled = !isExporting,
                tag = "report_last_reexport_btn",
                onClick = onReExport
            )
        }
    }
}

@Composable
private fun LastDownloadDetailRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    valueTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f, fill = false)
                .then(if (valueTag != null) Modifier.testTag(valueTag) else Modifier)
        )
    }
}
