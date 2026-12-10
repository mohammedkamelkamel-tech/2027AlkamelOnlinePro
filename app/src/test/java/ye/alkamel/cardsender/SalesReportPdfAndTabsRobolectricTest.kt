package ye.alkamel.cardsender

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import ye.alkamel.cardsender.ui.screens.SalesReportScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight Robolectric shadow for [PdfDocument] because the host JVM lacks Android's native
 * Skia PDF backend (nativeCreateDocument returns 0). Provides a genuine [Canvas] backed by an
 * in-memory [Bitmap] so all [StaticLayout] Arabic RTL drawing code executes end-to-end.
 */
@Implements(PdfDocument::class)
class ShadowTestPdfDocument {
    private val finishedPages = mutableListOf<PdfDocument.PageInfo>()
    private val bitmaps = mutableListOf<Bitmap>()
    private var closed = false

    @Implementation
    fun __constructor__() {
        closed = false
    }

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
        check(!closed) { "document is closed!" }
        val bmp = Bitmap.createBitmap(
            pageInfo.pageWidth.coerceAtLeast(1),
            pageInfo.pageHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        bitmaps.add(bmp)
        val canvas = Canvas(bmp)
        return ReflectionHelpers.callConstructor(
            PdfDocument.Page::class.java,
            ReflectionHelpers.ClassParameter.from(Canvas::class.java, canvas),
            ReflectionHelpers.ClassParameter.from(PdfDocument.PageInfo::class.java, pageInfo)
        )
    }

    @Implementation
    fun finishPage(page: PdfDocument.Page) {
        check(!closed) { "document is closed!" }
        finishedPages.add(page.info)
    }

    @Implementation
    fun writeTo(out: OutputStream) {
        check(!closed) { "document is closed!" }
        val payload = buildString {
            appendLine("%PDF-1.4")
            appendLine("% AlKamel Sales Report Test PDF (${finishedPages.size} page(s))")
            appendLine("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj")
            appendLine("2 0 obj << /Type /Pages /Count ${finishedPages.size.coerceAtLeast(1)} >> endobj")
            appendLine("%%EOF")
        }
        out.write(payload.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    @Implementation
    fun close() {
        closed = true
        bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        bitmaps.clear()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    qualifiers = "w411dp-h915dp-xxhdpi",
    shadows = [ShadowTestPdfDocument::class]
)
class SalesReportPdfAndTabsRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        CardStore.initializeFiles(context)
        SalesReportPdfManager.clearLastExported(context)
        File(context.filesDir, StorageConstants.SALES_REPORTS_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
    }

    private fun sampleSnapshot(): SalesReportSnapshot {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return SalesReportSnapshot(
            fromDate = today,
            toDate = today,
            isAllTime = false,
            simLabel = "جميع الشرائح",
            operationsCount = 3,
            totalSales = 600,
            walletTransfersTotal = 1500.0,
            walletSubscribersCount = 4,
            activeLoansCount = 1,
            categoryBreakdown = listOf(
                Triple(100, 1, 100),
                Triple(250, 2, 500)
            ),
            dailyBreakdown = listOf(
                Triple(today, 3, 600)
            )
        )
    }

    @Test
    fun `exportReportPdf generates saved file persists last export builds FileProvider intents and handles missing viewer safely`() {
        assertNull(SalesReportPdfManager.loadLastExported(context))

        val snapshot = sampleSnapshot()
        val exportResult = SalesReportPdfManager.exportReportPdf(context, snapshot)
        assertTrue("Expected exportReportPdf to succeed: ${exportResult.errorMessage}", exportResult.success)

        val record = exportResult.record
        assertNotNull(record)
        record!!
        assertTrue(record.fileName.startsWith("Alkamel_Online_Pro_Report_"))
        assertTrue(record.fileName.endsWith(".pdf"))
        assertTrue(record.sizeBytes > 0L)
        assertTrue(record.fileExists())
        assertTrue(File(record.filePath).readText().startsWith("%PDF-1.4"))
        assertTrue(record.exportedAtFormatted.isNotBlank())
        assertEquals(snapshot.periodDisplay, record.periodLabel)
        assertEquals("جميع الشرائح", record.simLabel)

        // Verify persistence across restarts
        val reloaded = SalesReportPdfManager.loadLastExported(context)
        assertNotNull(reloaded)
        assertEquals(record.fileName, reloaded!!.fileName)
        assertEquals(record.filePath, reloaded.filePath)
        assertEquals(record.displayFolder, reloaded.displayFolder)
        assertEquals(record.exportedAtFormatted, reloaded.exportedAtFormatted)
        assertEquals(record.sizeBytes, reloaded.sizeBytes)

        // Verify FileProvider URI and safe ACTION_VIEW / ACTION_SEND intents
        val uri = SalesReportPdfManager.resolvePdfUri(context, reloaded)
        assertNotNull(uri)
        assertEquals("content", uri!!.scheme)
        assertTrue(uri.authority!!.endsWith(".fileprovider"))

        val openIntent = SalesReportPdfManager.buildOpenPdfIntent(context, reloaded)
        assertNotNull(openIntent)
        assertEquals(Intent.ACTION_VIEW, openIntent!!.action)
        assertEquals("application/pdf", openIntent.type)
        assertTrue((openIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val shareIntent = SalesReportPdfManager.buildSharePdfIntent(context, reloaded)
        assertNotNull(shareIntent)
        assertEquals(Intent.ACTION_SEND, shareIntent!!.action)
        assertEquals("application/pdf", shareIntent.type)
        assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        // No external PDF viewer installed in Robolectric -> must return false cleanly without crashing
        val opened = SalesReportPdfManager.openPdfSafely(context, reloaded, showFallbackToast = true)
        assertFalse(opened)
    }

    @Test
    fun `SalesReportScreen displays Preview and Last Download tabs formatted preview table and empty state`() {
        CardStore.recordSale(context, 100, "772072056", "100112233", 1)
        CardStore.recordSale(context, 250, "771234567", "250445566", 1)
        CardStore.recordSale(context, 250, "773334455", "250778899", 2)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                SalesReportScreen(onBack = {})
            }
        }

        // Both tabs are displayed
        composeRule.onNodeWithTag("sales_report_tabs_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("report_tab_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("report_tab_last_download").assertIsDisplayed()
        composeRule.onNodeWithText("عرض").assertIsDisplayed()
        composeRule.onNodeWithText("آخر تنزيل").assertIsDisplayed()

        // Scroll to formatted preview document card in «عرض»
        composeRule.onNodeWithTag("report_preview_list")
            .performScrollToNode(hasTestTag("report_preview_card"))

        composeRule.onNodeWithTag("report_preview_card").assertIsDisplayed()
        composeRule.onNodeWithText("شبكة الكامل - تقرير المبيعات التفصيلي").assertIsDisplayed()
        composeRule.onNodeWithTag("report_preview_category_table").assertIsDisplayed()
        composeRule.onNodeWithTag("report_preview_cat_row_100").assertIsDisplayed()
        composeRule.onNodeWithTag("report_preview_cat_row_250").assertIsDisplayed()
        composeRule.onNodeWithTag("report_export_pdf_btn").assertIsDisplayed()

        // Switch to «آخر تنزيل» when nothing has been exported yet -> empty state
        composeRule.onNodeWithTag("report_tab_last_download").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_last_download_empty").assertIsDisplayed()
        composeRule.onNodeWithText("لم يتم تصدير أي ملف PDF بعد").assertIsDisplayed()

        // Switch back to «عرض» -> preview data and report state remain intact
        composeRule.onNodeWithTag("report_tab_preview").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("report_preview_cat_row_250").assertIsDisplayed()
    }

    @Test
    fun `Last Download tab displays persisted PDF metadata and Open Share ReExport buttons safely`() {
        val exportResult = SalesReportPdfManager.exportReportPdf(context, sampleSnapshot())
        assertTrue(exportResult.success)
        val expectedRecord = exportResult.record!!

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                SalesReportScreen(onBack = {})
            }
        }

        // Switch to «آخر تنزيل» -> loads persisted metadata from SharedPreferences
        composeRule.onNodeWithTag("report_tab_last_download").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("report_last_download_card").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_file_name").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_file_folder").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_file_size").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_exported_at").assertIsDisplayed()

        composeRule.onNodeWithTag("report_last_open_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_share_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_reexport_btn").assertIsDisplayed()

        // Clicking «فتح الملف» when no PDF viewer is installed must not crash
        composeRule.onNodeWithTag("report_last_open_btn").performClick()
        composeRule.waitForIdle()

        // Persisted record remains valid
        assertEquals(expectedRecord.fileName, SalesReportPdfManager.loadLastExported(context)?.fileName)
    }

    @Test
    fun `clicking Export PDF button in Preview tab exports file and updates Last Download tab`() {
        CardStore.recordSale(context, 250, "772072056", "250998877", 1)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                SalesReportScreen(onBack = {})
            }
        }

        composeRule.onNodeWithTag("report_preview_list")
            .performScrollToNode(hasTestTag("report_preview_card"))

        composeRule.onNodeWithTag("report_export_pdf_btn").performClick()

        // Wait for Dispatchers.IO export coroutine to persist the new PDF
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            SalesReportPdfManager.loadLastExported(context) != null
        }
        composeRule.waitForIdle()

        // Switch to «آخر تنزيل» and verify the freshly exported PDF metadata is displayed
        composeRule.onNodeWithTag("report_tab_last_download").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_last_download_card").assertIsDisplayed()
        composeRule.onNodeWithTag("report_last_open_btn").assertIsDisplayed()
    }
}
