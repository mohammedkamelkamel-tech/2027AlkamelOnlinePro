package ye.alkamel.cardsender.ui.screens

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.LoanManager
import ye.alkamel.cardsender.SalesReportPdfManager
import ye.alkamel.cardsender.SalesReportSnapshot
import ye.alkamel.cardsender.WalletOperationStatus
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelChoiceChipsRow
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelHeroCard
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.DailySalesPoint
import ye.alkamel.cardsender.ui.components.PremiumSalesLineChart
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.components.SimSelectorBar
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import ye.alkamel.cardsender.ui.viewmodel.DashboardViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun SalesReportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val coroutineScope = rememberCoroutineScope()
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val today = remember { dateFormat.format(Date()) }

    var selectedTabName by rememberSaveable { mutableStateOf(SalesReportTab.PREVIEW.name) }
    val selectedTab = remember(selectedTabName) {
        runCatching { SalesReportTab.valueOf(selectedTabName) }.getOrDefault(SalesReportTab.PREVIEW)
    }
    var selectedSim by rememberSaveable { mutableIntStateOf(0) }
    var preset by rememberSaveable { mutableStateOf("WEEK") } // TODAY | WEEK | MONTH | ALL | CUSTOM
    var fromDate by rememberSaveable {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -6) }
        mutableStateOf(dateFormat.format(cal.time))
    }
    var toDate by rememberSaveable { mutableStateOf(today) }
    var query by rememberSaveable { mutableStateOf("") }

    var lastExportedPdf by remember { mutableStateOf(SalesReportPdfManager.loadLastExported(context)) }
    var isExportingPdf by remember { mutableStateOf(false) }
    var exportStatusMessage by remember { mutableStateOf<String?>(null) }
    var exportStatusIsError by remember { mutableStateOf(false) }

    val previewListState = rememberLazyListState()
    val lastDownloadListState = rememberLazyListState()

    fun applyPreset(key: String) {
        preset = key
        val cal = Calendar.getInstance()
        val end = dateFormat.format(cal.time)
        when (key) {
            "TODAY" -> {
                fromDate = end
                toDate = end
            }
            "WEEK" -> {
                cal.add(Calendar.DAY_OF_YEAR, -6)
                fromDate = dateFormat.format(cal.time)
                toDate = end
            }
            "MONTH" -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                fromDate = dateFormat.format(cal.time)
                toDate = end
            }
            "ALL" -> {
                fromDate = "2000-01-01"
                toDate = "2099-12-31"
            }
        }
    }

    fun pickDate(initial: String, onPicked: (String) -> Unit) {
        val cal = Calendar.getInstance()
        runCatching { dateFormat.parse(initial)?.let { cal.time = it } }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                cal.set(year, month, day)
                preset = "CUSTOM"
                onPicked(dateFormat.format(cal.time))
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    val allSales = remember(selectedSim) {
        if (selectedSim == 0) CardStore.sales(context) else CardStore.sales(context, selectedSim)
    }
    val filteredSales = remember(allSales, fromDate, toDate, preset, query) {
        val q = query.trim()
        allSales.filter { sale ->
            val day = sale.time.take(10)
            val inRange = if (preset == "ALL") true else (day >= fromDate && day <= toDate)
            val matchesQuery = q.isEmpty() || sale.phone.contains(q) || sale.card.contains(q) || sale.amount.toString().contains(q)
            inRange && matchesQuery
        }
    }
    val totalValue = remember(filteredSales) { filteredSales.sumOf { it.amount } }
    val categoryBreakdown = remember(filteredSales) {
        filteredSales
            .groupBy { it.amount }
            .entries
            .sortedBy { it.key }
            .map { (amount, list) -> Triple(amount, list.size, list.sumOf { it.amount }) }
    }
    val dailyBreakdown = remember(filteredSales) {
        filteredSales
            .groupBy { it.time.take(10) }
            .entries
            .sortedByDescending { it.key }
            .map { (day, list) -> Triple(day, list.size, list.sumOf { it.amount }) }
    }

    // Real chart series matching the selected range (or last 7 days when Today/empty)
    val chartPoints = remember(filteredSales, allSales, preset) {
        if (preset == "WEEK" || dailyBreakdown.size <= 1) {
            DashboardViewModel.buildLast7DaysSeries(allSales)
        } else {
            dailyBreakdown
                .take(7)
                .reversed()
                .map { (day, count, sum) ->
                    DailySalesPoint(
                        dateKey = day,
                        dayLabel = day.takeLast(5),
                        totalValue = sum,
                        salesCount = count
                    )
                }
        }
    }

    // Real supplementary analytics from AutoWallets & Loans
    val extraMetrics = remember {
        var walletTransfersTotal = 0.0
        var subscribersCount = 0
        runCatching {
            AutoWalletDb(context).use { db ->
                subscribersCount = db.getTotalSubscribersCount()
                walletTransfersTotal = db.getOperations(status = WalletOperationStatus.SUCCESS, limit = 1000)
                    .sumOf { it.transferAmount }
            }
        }
        val activeLoansCount = LoanManager.activeLoans(context).size
        Triple(walletTransfersTotal, subscribersCount, activeLoansCount)
    }

    val simDisplayLabel = remember(selectedSim) {
        when (selectedSim) {
            1 -> "SIM 1"
            2 -> "SIM 2"
            else -> "جميع الشرائح"
        }
    }

    val reportSnapshot = remember(
        fromDate,
        toDate,
        preset,
        simDisplayLabel,
        filteredSales,
        totalValue,
        extraMetrics,
        categoryBreakdown,
        dailyBreakdown
    ) {
        SalesReportSnapshot(
            fromDate = fromDate,
            toDate = toDate,
            isAllTime = preset == "ALL",
            simLabel = simDisplayLabel,
            operationsCount = filteredSales.size,
            totalSales = totalValue,
            walletTransfersTotal = extraMetrics.first,
            walletSubscribersCount = extraMetrics.second,
            activeLoansCount = extraMetrics.third,
            categoryBreakdown = categoryBreakdown,
            dailyBreakdown = dailyBreakdown
        )
    }

    fun exportAndAutoOpenPdf() {
        if (isExportingPdf) return
        isExportingPdf = true
        exportStatusMessage = null
        exportStatusIsError = false
        val snapshotToExport = reportSnapshot
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                SalesReportPdfManager.exportReportPdf(context, snapshotToExport)
            }
            withContext(Dispatchers.Main) {
                isExportingPdf = false
                val record = result.record
                if (result.success && record != null) {
                    lastExportedPdf = record
                    exportStatusIsError = false
                    exportStatusMessage = "تم حفظ ملف PDF بنجاح (${record.fileName}) في ${record.displayFolder}"
                    Toast.makeText(
                        context,
                        "تم حفظ تقرير المبيعات PDF بنجاح وجاري فتحه…",
                        Toast.LENGTH_SHORT
                    ).show()
                    SalesReportPdfManager.openPdfSafely(context, record, showFallbackToast = true)
                } else {
                    exportStatusIsError = true
                    exportStatusMessage = result.errorMessage ?: "تعذر إنشاء ملف الـ PDF"
                    Toast.makeText(context, exportStatusMessage, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun buildSummaryText(): String {
        val periodText = if (preset == "ALL") "كل الفترات" else "$fromDate إلى $toDate"
        return buildString {
            appendLine("تقرير مبيعات الكامل اونلاين برو")
            appendLine("الشريحة: $simDisplayLabel")
            appendLine("الفترة: $periodText")
            appendLine("عدد الكروت: ${filteredSales.size}")
            appendLine("الإجمالي: $totalValue ريال")
            if (categoryBreakdown.isNotEmpty()) {
                appendLine("--- تفصيل الفئات ---")
                categoryBreakdown.forEach { (amount, count, sum) ->
                    appendLine("فئة $amount ريال: $count كرت = $sum ريال")
                }
            }
        }
    }

    fun copySummary() {
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText("sales_report", buildSummaryText()))
        Toast.makeText(context, "تم نسخ ملخص التقرير للحافظة", Toast.LENGTH_SHORT).show()
    }

    fun shareSummary() {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "تقرير مبيعات الكامل اونلاين برو")
            putExtra(Intent.EXTRA_TEXT, buildSummaryText())
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "مشاركة التقرير"))
        }.onFailure {
            copySummary()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "تقرير المبيعات التفصيلي",
            subtitle = if (preset == "ALL") "التقارير والإحصائيات • جميع الفترات" else "${ArabicTextFormat.ltr(fromDate)} — ${ArabicTextFormat.ltr(toDate)}",
            onBack = onBack
        )

        // Instant, State-Preserving 2-Tab Switcher: «عرض» | «آخر تنزيل»
        SalesReportTabsBar(
            selectedTab = selectedTab,
            hasLastDownload = lastExportedPdf != null,
            onSelectTab = { tab -> selectedTabName = tab.name },
            modifier = Modifier
                .widthIn(max = 760.dp)
                .padding(horizontal = AlKamelSpacing.screenHorizontal, vertical = 6.dp)
        )

        if (selectedTab == SalesReportTab.LAST_DOWNLOAD) {
            LazyColumn(
                state = lastDownloadListState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .testTag("report_last_download_list"),
                contentPadding = PaddingValues(
                    horizontal = AlKamelSpacing.screenHorizontal,
                    vertical = AlKamelSpacing.sm
                ),
                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
            ) {
                item {
                    SalesReportLastDownloadSection(
                        record = lastExportedPdf,
                        isExporting = isExportingPdf,
                        exportStatusMessage = exportStatusMessage,
                        exportStatusIsError = exportStatusIsError,
                        onOpenFile = { rec -> SalesReportPdfManager.openPdfSafely(context, rec, showFallbackToast = true) },
                        onShareFile = { rec -> SalesReportPdfManager.sharePdfSafely(context, rec) },
                        onReExport = ::exportAndAutoOpenPdf,
                        onSwitchToPreview = { selectedTabName = SalesReportTab.PREVIEW.name }
                    )
                }
                item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
            }
        } else {
            LazyColumn(
                state = previewListState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .testTag("report_preview_list"),
                contentPadding = PaddingValues(
                    horizontal = AlKamelSpacing.screenHorizontal,
                    vertical = AlKamelSpacing.xs
                ),
                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
            ) {
                item {
                    SimSelectorBar(
                        selectedSim = selectedSim,
                        onSelect = { selectedSim = it },
                        includeAll = true
                    )
                }

            item {
                AlKamelChoiceChipsRow(
                    items = listOf(
                        "TODAY" to "اليوم",
                        "WEEK" to "آخر 7 أيام",
                        "MONTH" to "هذا الشهر",
                        "ALL" to "الكل"
                    ),
                    selected = preset,
                    onSelect = ::applyPreset
                )
            }

            // Hero Analytics Chart Card in Royal Blue Bento Identity
            item {
                AlKamelHeroCard(brush = ye.alkamel.cardsender.ui.theme.AlkamelColors.BlueHeroGradient) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إجمالي المبيعات",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = ArabicTextFormat.riyal(totalValue),
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        AlKamelBadge(
                            label = "${ArabicTextFormat.number(filteredSales.size)} عملية",
                            tone = BadgeTone.GOLD,
                            showDot = false
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                    PremiumSalesLineChart(
                        points = chartPoints,
                        heightDp = 148
                    )
                }
            }

            // Formatted Arabic RTL Report Preview Document Card + Primary PDF Export CTA
            item {
                SalesReportPreviewDocumentCard(
                    snapshot = reportSnapshot,
                    isExporting = isExportingPdf,
                    exportStatusMessage = exportStatusMessage,
                    exportStatusIsError = exportStatusIsError,
                    onExportPdf = ::exportAndAutoOpenPdf
                )
            }

            item {
                AlKamelCard {
                    Text("تحديد فترة مخصصة", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                    ) {
                        AlKamelOutlinedButton(
                            text = "من: ${if (preset == "ALL") "البداية" else fromDate}",
                            icon = AlKamelIcons.Calendar,
                            modifier = Modifier.weight(1f),
                            tag = "report_from_date_btn",
                            onClick = { pickDate(if (preset == "ALL") today else fromDate) { fromDate = it } }
                        )
                        AlKamelOutlinedButton(
                            text = "إلى: ${if (preset == "ALL") "اليوم" else toDate}",
                            icon = AlKamelIcons.Calendar,
                            modifier = Modifier.weight(1f),
                            tag = "report_to_date_btn",
                            onClick = { pickDate(if (preset == "ALL") today else toDate) { toDate = it } }
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                ) {
                    AlKamelPrimaryButton(
                        text = "نسخ ملخص التقرير",
                        icon = AlKamelIcons.Copy,
                        modifier = Modifier.weight(1f),
                        enabled = filteredSales.isNotEmpty(),
                        tag = "report_copy_summary_btn",
                        onClick = ::copySummary
                    )
                    AlKamelSecondaryButton(
                        text = "مشاركة",
                        icon = AlKamelIcons.Share,
                        modifier = Modifier.weight(0.65f),
                        enabled = filteredSales.isNotEmpty(),
                        tag = "report_share_summary_btn",
                        onClick = ::shareSummary
                    )
                }
            }

            if (categoryBreakdown.isNotEmpty()) {
                item { SectionHeader(title = "تفصيل المبيعات حسب الفئة") }
                items(categoryBreakdown, key = { it.first }) { (amount, count, sum) ->
                    AlKamelListItem(
                        title = "فئة ${ArabicTextFormat.riyal(amount)}",
                        subtitle = "الإجمالي: ${ArabicTextFormat.riyal(sum)}",
                        leadingIcon = AlKamelIcons.Card,
                        accentColor = ext.success,
                        trailingBadgeLabel = "${ArabicTextFormat.number(count)} كرت",
                        trailingBadgeTone = BadgeTone.SUCCESS
                    )
                }
            }

            if (dailyBreakdown.isNotEmpty()) {
                item { SectionHeader(title = "التفصيل اليومي (${ArabicTextFormat.number(dailyBreakdown.size)} يوم)") }
                items(dailyBreakdown.take(60), key = { "day_${it.first}" }) { (day, count, sum) ->
                    AlKamelListItem(
                        title = ArabicTextFormat.ltr(day),
                        subtitle = "إجمالي اليوم: ${ArabicTextFormat.riyal(sum)}",
                        leadingIcon = AlKamelIcons.SalesReport,
                        accentColor = ext.amberStart,
                        trailingBadgeLabel = "${ArabicTextFormat.number(count)} كرت",
                        trailingBadgeTone = BadgeTone.INFO
                    )
                }
            }

            item {
                SectionHeader(title = "البحث داخل التقرير")
                AlKamelSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "ابحث برقم الكرت أو رقم العميل…",
                    tag = "report_search_bar"
                )
            }

            if (filteredSales.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.SalesReport,
                        title = "لا توجد مبيعات في هذه الفترة",
                        description = "جرّب توسيع نطاق التاريخ أو التبديل إلى «الكل»."
                    )
                }
            } else {
                itemsIndexed(filteredSales.take(150), key = { idx, s -> "${s.card}_$idx" }) { _, sale ->
                    AlKamelListItem(
                        title = "${ArabicTextFormat.riyal(sale.amount)} • ${ArabicTextFormat.ltr(sale.phone)}",
                        subtitle = "كرت: ${ArabicTextFormat.ltr(sale.card)}",
                        meta = ArabicTextFormat.ltr(sale.time),
                        leadingIcon = AlKamelIcons.Sales,
                        accentColor = ext.success,
                        trailingBadgeLabel = ArabicTextFormat.simLabel(sale.sim),
                        trailingBadgeTone = if (sale.sim == 2) BadgeTone.SIM2 else BadgeTone.SIM1
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
        }
    }
}
