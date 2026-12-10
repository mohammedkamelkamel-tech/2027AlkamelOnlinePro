package ye.alkamel.cardsender

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Snapshot of «تقرير المبيعات التفصيلي» used for both on-screen RTL preview
 * and native Arabic RTL PDF export.
 */
data class SalesReportSnapshot(
    val fromDate: String,
    val toDate: String,
    val isAllTime: Boolean,
    val simLabel: String,
    val operationsCount: Int,
    val totalSales: Int,
    val walletTransfersTotal: Double,
    val walletSubscribersCount: Int,
    val activeLoansCount: Int,
    val categoryBreakdown: List<Triple<Int, Int, Int>>,
    val dailyBreakdown: List<Triple<String, Int, Int>> = emptyList()
) {
    val periodDisplay: String
        get() = if (isAllTime) "جميع الفترات" else "من $fromDate إلى $toDate"
}

/**
 * Persisted metadata for the most recently exported sales report PDF («آخر تنزيل»).
 */
data class LastExportedPdfRecord(
    val fileName: String,
    val filePath: String,
    val displayFolder: String,
    val publicUriString: String?,
    val sizeBytes: Long,
    val exportedAtFormatted: String,
    val exportedAtMillis: Long,
    val periodLabel: String,
    val simLabel: String
) {
    fun fileExists(): Boolean = filePath.isNotBlank() && File(filePath).let { it.exists() && it.length() > 0L }
}

data class ExportPdfResult(
    val success: Boolean,
    val record: LastExportedPdfRecord? = null,
    val errorMessage: String? = null
)

/**
 * Generates properly shaped Arabic RTL PDF reports using Android's native [PdfDocument]
 * and HarfBuzz [StaticLayout] with bundled Cairo typeface (zero disconnected/reversed glyphs),
 * persists the latest export metadata across app restarts, and safely opens/shares via [FileProvider].
 */
object SalesReportPdfManager {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val MARGIN_TOP = 36f
    private const val MARGIN_BOTTOM = 44f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

    private const val KEY_FILE_NAME = "last_file_name"
    private const val KEY_FILE_PATH = "last_file_path"
    private const val KEY_DISPLAY_FOLDER = "last_display_folder"
    private const val KEY_PUBLIC_URI = "last_public_uri"
    private const val KEY_SIZE_BYTES = "last_size_bytes"
    private const val KEY_EXPORTED_AT_TEXT = "last_exported_at_text"
    private const val KEY_EXPORTED_AT_MILLIS = "last_exported_at_millis"
    private const val KEY_PERIOD_LABEL = "last_period_label"
    private const val KEY_SIM_LABEL = "last_sim_label"

    private const val PUBLIC_SUBFOLDER = "AlKamel-Reports"

    private fun reportsDir(context: Context): File =
        File(context.filesDir, StorageConstants.SALES_REPORTS_DIR).apply { mkdirs() }

    private fun prefs(context: Context) =
        context.getSharedPreferences(StorageConstants.PREF_SALES_REPORT_PDF, Context.MODE_PRIVATE)

    fun formatNumber(value: Number): String =
        NumberFormat.getIntegerInstance(Locale.US).format(value.toLong())

    fun formatRiyal(value: Number): String = "${formatNumber(value)} ريال"

    fun formatFileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
        }
    }

    /**
     * Generates an Arabic RTL PDF report for [snapshot], saves an internal FileProvider copy,
     * optionally mirrors a public copy in Downloads/AlKamel-Reports (API 29+ via MediaStore,
     * zero storage permissions), and persists [LastExportedPdfRecord].
     */
    fun exportReportPdf(
        context: Context,
        snapshot: SalesReportSnapshot,
        nowMillis: Long = System.currentTimeMillis()
    ): ExportPdfResult {
        val app = context.applicationContext
        val document = PdfDocument()
        return try {
            val arabicBase = runCatching {
                ResourcesCompat.getFont(app, R.font.cairo)
            }.getOrNull() ?: Typeface.DEFAULT
            val arabicBold = Typeface.create(arabicBase, Typeface.BOLD)
            val arabicRegular = Typeface.create(arabicBase, Typeface.NORMAL)

            val stampForFile = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMillis))
            val stampForDisplay = SimpleDateFormat("yyyy-MM-dd • HH:mm", Locale.US).format(Date(nowMillis))
            val fileName = "Alkamel_Online_Pro_Report_$stampForFile.pdf"

            renderDocumentPages(
                document = document,
                snapshot = snapshot,
                exportedAtDisplay = stampForDisplay,
                regularTypeface = arabicRegular,
                boldTypeface = arabicBold
            )

            val outDir = reportsDir(app)
            val targetFile = File(outDir, fileName)
            FileOutputStream(targetFile).use { fos ->
                document.writeTo(fos)
                fos.flush()
            }

            if (!targetFile.exists() || targetFile.length() <= 0L) {
                return ExportPdfResult(false, errorMessage = "تعذر حفظ ملف الـ PDF؛ الملف الناتج فارغ")
            }

            val publicCopy = mirrorToPublicDownloads(app, targetFile, fileName)
            val displayFolder = publicCopy?.second ?: "التخزين الداخلي للتطبيق / تقارير الكامل"

            val record = LastExportedPdfRecord(
                fileName = fileName,
                filePath = targetFile.absolutePath,
                displayFolder = displayFolder,
                publicUriString = publicCopy?.first?.toString(),
                sizeBytes = targetFile.length(),
                exportedAtFormatted = stampForDisplay,
                exportedAtMillis = nowMillis,
                periodLabel = snapshot.periodDisplay,
                simLabel = snapshot.simLabel
            )
            saveLastExported(app, record)
            pruneOldInternalCopies(outDir, keepFileName = fileName)

            ExportPdfResult(success = true, record = record)
        } catch (e: Exception) {
            ExportPdfResult(
                success = false,
                errorMessage = "تعذر إنشاء ملف الـ PDF: ${e.message ?: "خطأ غير متوقع"}"
            )
        } finally {
            runCatching { document.close() }
        }
    }

    private fun mirrorToPublicDownloads(context: Context, sourceFile: File, fileName: String): Pair<Uri, String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_SUBFOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                    out.flush()
                } ?: return null
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri to "Downloads/$PUBLIC_SUBFOLDER"
            } catch (_: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        }.getOrNull()
    }

    private fun pruneOldInternalCopies(dir: File, keepFileName: String) {
        runCatching {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pdf") }
                ?.sortedByDescending { it.lastModified() }
                ?: return
            files.drop(5).forEach { old ->
                if (old.name != keepFileName) {
                    runCatching { old.delete() }
                }
            }
        }
    }

    fun saveLastExported(context: Context, record: LastExportedPdfRecord) {
        prefs(context).edit()
            .putString(KEY_FILE_NAME, record.fileName)
            .putString(KEY_FILE_PATH, record.filePath)
            .putString(KEY_DISPLAY_FOLDER, record.displayFolder)
            .putString(KEY_PUBLIC_URI, record.publicUriString.orEmpty())
            .putLong(KEY_SIZE_BYTES, record.sizeBytes)
            .putString(KEY_EXPORTED_AT_TEXT, record.exportedAtFormatted)
            .putLong(KEY_EXPORTED_AT_MILLIS, record.exportedAtMillis)
            .putString(KEY_PERIOD_LABEL, record.periodLabel)
            .putString(KEY_SIM_LABEL, record.simLabel)
            .commit()
    }

    fun loadLastExported(context: Context): LastExportedPdfRecord? {
        val p = prefs(context)
        val fileName = p.getString(KEY_FILE_NAME, null)?.takeIf { it.isNotBlank() } ?: return null
        val filePath = p.getString(KEY_FILE_PATH, "").orEmpty()
        val displayFolder = p.getString(KEY_DISPLAY_FOLDER, "التخزين الداخلي للتطبيق / تقارير الكامل").orEmpty()
        val publicUri = p.getString(KEY_PUBLIC_URI, null)?.takeIf { it.isNotBlank() }
        val file = if (filePath.isNotBlank()) File(filePath) else null
        val liveSize = if (file != null && file.exists()) file.length() else p.getLong(KEY_SIZE_BYTES, 0L)
        return LastExportedPdfRecord(
            fileName = fileName,
            filePath = filePath,
            displayFolder = displayFolder,
            publicUriString = publicUri,
            sizeBytes = liveSize,
            exportedAtFormatted = p.getString(KEY_EXPORTED_AT_TEXT, "").orEmpty(),
            exportedAtMillis = p.getLong(KEY_EXPORTED_AT_MILLIS, 0L),
            periodLabel = p.getString(KEY_PERIOD_LABEL, "").orEmpty(),
            simLabel = p.getString(KEY_SIM_LABEL, "").orEmpty()
        )
    }

    fun clearLastExported(context: Context) {
        prefs(context).edit().clear().commit()
    }

    fun resolvePdfUri(context: Context, record: LastExportedPdfRecord): Uri? {
        val file = File(record.filePath)
        if (record.filePath.isNotBlank() && file.exists() && file.length() > 0L) {
            runCatching {
                return FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }
        }
        return record.publicUriString?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
    }

    fun buildOpenPdfIntent(context: Context, record: LastExportedPdfRecord): Intent? {
        val uri = resolvePdfUri(context, record) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
            clipData = ClipData.newRawUri(record.fileName, uri)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun buildSharePdfIntent(context: Context, record: LastExportedPdfRecord): Intent? {
        val uri = resolvePdfUri(context, record) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "شبكة الكامل - تقرير المبيعات التفصيلي")
            putExtra(Intent.EXTRA_TEXT, "تقرير المبيعات التفصيلي (${record.periodLabel}) - ${record.fileName}")
            clipData = ClipData.newRawUri(record.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    private fun showToastSafely(context: Context, message: String, duration: Int) {
        val app = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(app, message, duration).show()
        } else {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, message, duration).show()
            }
        }
    }

    /**
     * Safely opens the exported PDF in an installed PDF viewer via [FileProvider].
     * Never crashes if no PDF viewer is installed or if the user stays inside the app.
     */
    fun openPdfSafely(context: Context, record: LastExportedPdfRecord, showFallbackToast: Boolean = true): Boolean {
        val intent = buildOpenPdfIntent(context, record)
        if (intent == null) {
            if (showFallbackToast) {
                showToastSafely(
                    context,
                    "ملف التقرير غير متاح حالياً؛ اضغط «إعادة التصدير» لتوليده مجدداً",
                    Toast.LENGTH_LONG
                )
            }
            return false
        }
        val canResolve = runCatching {
            intent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
        if (!canResolve) {
            if (showFallbackToast) {
                showToastSafely(
                    context,
                    "تم حفظ ملف الـ PDF بنجاح، ولم يتم العثور على عارض PDF مثبت؛ يمكنك مشاركته من تبويب «آخر تنزيل»",
                    Toast.LENGTH_LONG
                )
            }
            return false
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            if (showFallbackToast) {
                showToastSafely(
                    context,
                    "لا يوجد تطبيق لفتح ملفات PDF على الجهاز؛ يمكنك مشاركة الملف من «آخر تنزيل»",
                    Toast.LENGTH_LONG
                )
            }
            false
        } catch (_: Exception) {
            if (showFallbackToast) {
                showToastSafely(
                    context,
                    "تعذر فتح ملف الـ PDF تلقائياً؛ يمكنك فتحه أو مشاركته من تبويب «آخر تنزيل»",
                    Toast.LENGTH_LONG
                )
            }
            false
        }
    }

    fun sharePdfSafely(context: Context, record: LastExportedPdfRecord): Boolean {
        val intent = buildSharePdfIntent(context, record)
        if (intent == null) {
            showToastSafely(
                context,
                "ملف التقرير غير متاح للمشاركة؛ اضغط «إعادة التصدير» أولاً",
                Toast.LENGTH_SHORT
            )
            return false
        }
        return try {
            val chooser = Intent.createChooser(intent, "مشاركة تقرير المبيعات PDF").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            showToastSafely(context, "تعذر مشاركة ملف الـ PDF على هذا الجهاز", Toast.LENGTH_SHORT)
            false
        }
    }

    // =========================================================================
    // Native Arabic RTL PDF Layout Renderer (PdfDocument + StaticLayout)
    // =========================================================================

    private fun renderDocumentPages(
        document: PdfDocument,
        snapshot: SalesReportSnapshot,
        exportedAtDisplay: String,
        regularTypeface: Typeface,
        boldTypeface: Typeface
    ) {
        val primaryBlue = Color.parseColor("#1D4ED8")
        val darkSlate = Color.parseColor("#0F172A")
        val mutedText = Color.parseColor("#475569")
        val accentOrange = Color.parseColor("#EA580C")
        val headerBg = Color.parseColor("#EFF6FF")
        val stripeBg = Color.parseColor("#F8FAFC")
        val borderColor = Color.parseColor("#CBD5E1")
        val totalRowBg = Color.parseColor("#FFF7ED")

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
            color = borderColor
        }

        fun makeTextPaint(sizeSp: Float, color: Int, bold: Boolean = false): TextPaint =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = sizeSp
                this.color = color
                typeface = if (bold) boldTypeface else regularTypeface
            }

        fun drawRtlText(
            canvas: Canvas,
            text: String,
            paint: TextPaint,
            left: Float,
            top: Float,
            width: Float,
            alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
        ): Float {
            val safeWidth = width.toInt().coerceAtLeast(24)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
                .setAlignment(alignment)
                .setTextDirection(TextDirectionHeuristics.RTL)
                .setIncludePad(false)
                .setLineSpacing(2f, 1.08f)
                .build()
            canvas.save()
            canvas.translate(left, top)
            layout.draw(canvas)
            canvas.restore()
            return layout.height.toFloat()
        }

        var pageNumber = 1
        var currentPage = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = currentPage.canvas
        var y = MARGIN_TOP

        fun drawFooter(c: Canvas, pageNo: Int) {
            val footerY = PAGE_HEIGHT - 28f
            strokePaint.color = borderColor
            c.drawLine(MARGIN_X, footerY - 6f, PAGE_WIDTH - MARGIN_X, footerY - 6f, strokePaint)
            val footerPaint = makeTextPaint(8.5f, mutedText, bold = false)
            drawRtlText(
                c,
                "الكامل اونلاين برو • تم التصدير في $exportedAtDisplay • صفحة $pageNo",
                footerPaint,
                MARGIN_X,
                footerY,
                CONTENT_WIDTH,
                Layout.Alignment.ALIGN_CENTER
            )
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                drawFooter(canvas, pageNumber)
                document.finishPage(currentPage)
                pageNumber++
                currentPage = document.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                )
                canvas = currentPage.canvas
                y = MARGIN_TOP
            }
        }

        // 1) Branded Header Card
        val headerRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 86f)
        fillPaint.color = primaryBlue
        canvas.drawRoundRect(headerRect, 12f, 12f, fillPaint)

        val titlePaint = makeTextPaint(16.5f, Color.WHITE, bold = true)
        val subHeaderPaint = makeTextPaint(10.5f, Color.parseColor("#DBEAFE"), bold = false)
        drawRtlText(
            canvas,
            "شبكة الكامل - تقرير المبيعات التفصيلي",
            titlePaint,
            MARGIN_X + 16f,
            y + 14f,
            CONTENT_WIDTH - 32f
        )
        drawRtlText(
            canvas,
            "الفترة الزمنية: ${snapshot.periodDisplay}   |   الشريحة: ${snapshot.simLabel}",
            subHeaderPaint,
            MARGIN_X + 16f,
            y + 44f,
            CONTENT_WIDTH - 32f
        )
        drawRtlText(
            canvas,
            "تاريخ التصدير: $exportedAtDisplay",
            makeTextPaint(9.5f, Color.parseColor("#BFDBFE"), bold = false),
            MARGIN_X + 16f,
            y + 64f,
            CONTENT_WIDTH - 32f
        )
        y += 102f

        // 2) Section: Statistical Summary (4 Metrics in 2x2 RTL Cards)
        val sectionTitlePaint = makeTextPaint(12.5f, darkSlate, bold = true)
        drawRtlText(canvas, "الملخص الإحصائي للفترة", sectionTitlePaint, MARGIN_X, y, CONTENT_WIDTH)
        y += 22f

        val summaryItems = listOf(
            Triple("عدد العمليات في الفترة", "${formatNumber(snapshot.operationsCount)} عملية", darkSlate),
            Triple("إجمالي المبيعات", formatRiyal(snapshot.totalSales), accentOrange),
            Triple(
                "إجمالي تحويلات المحافظ الناجحة",
                "${String.format(Locale.US, "%,.0f", snapshot.walletTransfersTotal)} ريال",
                primaryBlue
            ),
            Triple(
                "مشتركو المحافظ / السلف النشطة",
                "${formatNumber(snapshot.walletSubscribersCount)} مشترك / ${formatNumber(snapshot.activeLoansCount)} سلفة",
                darkSlate
            )
        )

        val cardGap = 10f
        val cardWidth = (CONTENT_WIDTH - cardGap) / 2f
        val cardHeight = 52f
        val labelPaint = makeTextPaint(9.5f, mutedText, bold = false)

        for (rowIdx in 0 until 2) {
            ensureSpace(cardHeight + 10f)
            // In RTL visual order: first item on the RIGHT, second item on the LEFT
            val rightItem = summaryItems[rowIdx * 2]
            val leftItem = summaryItems[rowIdx * 2 + 1]
            val pairs = listOf(
                (MARGIN_X + cardWidth + cardGap) to rightItem,
                MARGIN_X to leftItem
            )
            for ((cardLeft, metric) in pairs) {
                val rect = RectF(cardLeft, y, cardLeft + cardWidth, y + cardHeight)
                fillPaint.color = stripeBg
                canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
                strokePaint.color = borderColor
                canvas.drawRoundRect(rect, 8f, 8f, strokePaint)

                drawRtlText(canvas, metric.first, labelPaint, cardLeft + 10f, y + 8f, cardWidth - 20f)
                drawRtlText(
                    canvas,
                    metric.second,
                    makeTextPaint(12.5f, metric.third, bold = true),
                    cardLeft + 10f,
                    y + 27f,
                    cardWidth - 20f
                )
            }
            y += cardHeight + 10f
        }
        y += 8f

        // 3) Section: Sales Breakdown by Category Table
        ensureSpace(72f)
        drawRtlText(canvas, "تفصيل المبيعات حسب الفئة", sectionTitlePaint, MARGIN_X, y, CONTENT_WIDTH)
        y += 22f

        val colTotalW = CONTENT_WIDTH * 0.36f
        val colCountW = CONTENT_WIDTH * 0.28f
        val colCatW = CONTENT_WIDTH - colTotalW - colCountW

        // RTL visual columns (Right -> Center -> Left): الفئة | عدد الكروت | الإجمالي
        val colTotalLeft = MARGIN_X
        val colCountLeft = MARGIN_X + colTotalW
        val colCatLeft = MARGIN_X + colTotalW + colCountW

        val thPaint = makeTextPaint(10.5f, primaryBlue, bold = true)
        val tdPaint = makeTextPaint(10f, darkSlate, bold = false)
        val tdBoldPaint = makeTextPaint(10.5f, darkSlate, bold = true)

        fun drawCategoryTableHeader() {
            val rowH = 26f
            val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH)
            fillPaint.color = headerBg
            canvas.drawRect(rect, fillPaint)
            strokePaint.color = borderColor
            canvas.drawRect(rect, strokePaint)
            drawRtlText(canvas, "الفئة", thPaint, colCatLeft + 8f, y + 6f, colCatW - 16f)
            drawRtlText(canvas, "عدد الكروت", thPaint, colCountLeft + 6f, y + 6f, colCountW - 12f, Layout.Alignment.ALIGN_CENTER)
            drawRtlText(canvas, "الإجمالي", thPaint, colTotalLeft + 8f, y + 6f, colTotalW - 16f)
            y += rowH
        }

        drawCategoryTableHeader()

        if (snapshot.categoryBreakdown.isEmpty()) {
            val rowH = 30f
            val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH)
            fillPaint.color = Color.WHITE
            canvas.drawRect(rect, fillPaint)
            canvas.drawRect(rect, strokePaint)
            drawRtlText(
                canvas,
                "لا توجد مبيعات مسجلة خلال هذه الفترة",
                makeTextPaint(10f, mutedText, bold = false),
                MARGIN_X + 10f,
                y + 8f,
                CONTENT_WIDTH - 20f,
                Layout.Alignment.ALIGN_CENTER
            )
            y += rowH
        } else {
            snapshot.categoryBreakdown.forEachIndexed { idx, (amount, count, sum) ->
                val rowH = 25f
                if (y + rowH > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    ensureSpace(rowH + 30f)
                    drawCategoryTableHeader()
                }
                val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH)
                fillPaint.color = if (idx % 2 == 0) Color.WHITE else stripeBg
                canvas.drawRect(rect, fillPaint)
                strokePaint.color = borderColor
                canvas.drawRect(rect, strokePaint)

                drawRtlText(canvas, "فئة ${formatRiyal(amount)}", tdBoldPaint, colCatLeft + 8f, y + 5f, colCatW - 16f)
                drawRtlText(
                    canvas,
                    "${formatNumber(count)} كرت",
                    tdPaint,
                    colCountLeft + 6f,
                    y + 5f,
                    colCountW - 12f,
                    Layout.Alignment.ALIGN_CENTER
                )
                drawRtlText(
                    canvas,
                    formatRiyal(sum),
                    makeTextPaint(10f, accentOrange, bold = true),
                    colTotalLeft + 8f,
                    y + 5f,
                    colTotalW - 16f
                )
                y += rowH
            }

            // Grand Total Row
            val totalRowH = 28f
            ensureSpace(totalRowH + 8f)
            val totalRect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + totalRowH)
            fillPaint.color = totalRowBg
            canvas.drawRect(totalRect, fillPaint)
            strokePaint.color = accentOrange
            canvas.drawRect(totalRect, strokePaint)
            strokePaint.color = borderColor

            drawRtlText(canvas, "الإجمالي الكلي", tdBoldPaint, colCatLeft + 8f, y + 6f, colCatW - 16f)
            drawRtlText(
                canvas,
                "${formatNumber(snapshot.operationsCount)} كرت",
                tdBoldPaint,
                colCountLeft + 6f,
                y + 6f,
                colCountW - 12f,
                Layout.Alignment.ALIGN_CENTER
            )
            drawRtlText(
                canvas,
                formatRiyal(snapshot.totalSales),
                makeTextPaint(11f, accentOrange, bold = true),
                colTotalLeft + 8f,
                y + 6f,
                colTotalW - 16f
            )
            y += totalRowH
        }

        // 4) Optional Daily Summary Section
        if (snapshot.dailyBreakdown.isNotEmpty()) {
            y += 18f
            ensureSpace(64f)
            drawRtlText(
                canvas,
                "الملخص اليومي (${formatNumber(snapshot.dailyBreakdown.size)} يوم)",
                sectionTitlePaint,
                MARGIN_X,
                y,
                CONTENT_WIDTH
            )
            y += 22f

            fun drawDailyHeader() {
                val rowH = 24f
                val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH)
                fillPaint.color = headerBg
                canvas.drawRect(rect, fillPaint)
                canvas.drawRect(rect, strokePaint)
                drawRtlText(canvas, "التاريخ", thPaint, colCatLeft + 8f, y + 5f, colCatW - 16f)
                drawRtlText(canvas, "العمليات", thPaint, colCountLeft + 6f, y + 5f, colCountW - 12f, Layout.Alignment.ALIGN_CENTER)
                drawRtlText(canvas, "إجمالي اليوم", thPaint, colTotalLeft + 8f, y + 5f, colTotalW - 16f)
                y += rowH
            }

            drawDailyHeader()
            snapshot.dailyBreakdown.take(60).forEachIndexed { idx, (day, count, sum) ->
                val rowH = 23f
                if (y + rowH > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    ensureSpace(rowH + 28f)
                    drawDailyHeader()
                }
                val rect = RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH)
                fillPaint.color = if (idx % 2 == 0) Color.WHITE else stripeBg
                canvas.drawRect(rect, fillPaint)
                canvas.drawRect(rect, strokePaint)
                drawRtlText(canvas, day, tdPaint, colCatLeft + 8f, y + 4f, colCatW - 16f)
                drawRtlText(canvas, "${formatNumber(count)} كرت", tdPaint, colCountLeft + 6f, y + 4f, colCountW - 12f, Layout.Alignment.ALIGN_CENTER)
                drawRtlText(canvas, formatRiyal(sum), tdBoldPaint, colTotalLeft + 8f, y + 4f, colTotalW - 16f)
                y += rowH
            }
        }

        drawFooter(canvas, pageNumber)
        document.finishPage(currentPage)
    }
}
