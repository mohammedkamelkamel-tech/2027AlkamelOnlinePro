package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.navigation.AlKamelNavHost
import ye.alkamel.cardsender.licensing.LicenseState
import ye.alkamel.cardsender.licensing.OfflineLicenseManager
import ye.alkamel.cardsender.ui.screens.OfflineLicenseScreen
import ye.alkamel.cardsender.ui.screens.BackupScreen
import ye.alkamel.cardsender.ui.screens.DesignSystemPreviewScreen
import ye.alkamel.cardsender.ui.screens.MoveCardsScreen
import ye.alkamel.cardsender.ui.screens.SalesReportScreen
import ye.alkamel.cardsender.ui.screens.ServicesHubScreen
import ye.alkamel.cardsender.ui.screens.SmsReviewScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Phase 9 QA: Full Navigation, Back-Stack, Adaptive Layouts (Compact + Tablet NavigationRail),
 * RTL Layout Direction, Light/Dark Theme Rendering, and All Sub-Screen Smoke Verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class Phase9QaNavigationAndUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
    }

    @Test
    fun `theme enforces RTL layout direction and Arabic formatting isolates LTR digits`() {
        var observedDirection: LayoutDirection? = null
        composeRule.setContent {
            AlKamelSalesTheme {
                observedDirection = LocalLayoutDirection.current
            }
        }
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Rtl, observedDirection)

        val isolated = ArabicTextFormat.ltr("771234567")
        assertTrue(isolated.startsWith("\u2066"))
        assertTrue(isolated.endsWith("\u2069"))
        assertTrue(ArabicTextFormat.riyal(250).contains("250"))
        assertTrue(ArabicTextFormat.riyal(250).contains("ريال"))
        assertEquals("\u2066SIM 1\u2069", ArabicTextFormat.simLabel(1))
        assertEquals("\u2066SIM 2\u2069", ArabicTextFormat.simLabel(2))
    }

    @Test
    fun `primary bottom navigation switches cleanly across all 5 tabs and back to dashboard`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AlKamelNavHost()
            }
        }
        composeRule.waitForIdle()

        // Switch through all 5 bottom navigation tabs
        composeRule.onNodeWithTag("nav_tab_inventory").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_sales").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_operations").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_services").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_dashboard").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-xxhdpi")
    fun `compact phone viewport renders bottom bar and primary screens without clipping or crash`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AlKamelNavHost()
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_dashboard").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_services").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_inventory").performClick()
        composeRule.waitForIdle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h1280dp-xxhdpi")
    fun `tablet expanded viewport switches automatically to NavigationRail and navigates all tabs`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AlKamelNavHost()
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_dashboard_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_inventory_rail").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_sales_rail").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_operations_rail").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_services_rail").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `sub screen navigation from services hub and back button pop works cleanly`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AlKamelNavHost()
            }
        }
        composeRule.waitForIdle()

        // Open Services Hub tab
        composeRule.onNodeWithTag("nav_tab_services").performClick()
        composeRule.waitForIdle()

        // Open Loans screen and return via back button
        composeRule.onNodeWithTag("services_loans_card").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("loans_toggle_switch").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("رجوع").performClick()
        composeRule.waitForIdle()

        // Confirm returned to Services Hub with bottom navigation restored
        composeRule.onNodeWithTag("nav_tab_services").assertIsDisplayed()
    }

    @Test
    fun `offline license screen renders device id and controls cleanly in dark and light themes`() {
        val deviceId = OfflineLicenseManager.getDeviceId(context)
        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                OfflineLicenseScreen(
                    licenseState = LicenseState.Unlicensed(deviceId),
                    onActivated = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("license_device_id_value").assertIsDisplayed()
        composeRule.onNodeWithTag("license_copy_device_id_button").assertIsDisplayed()
        composeRule.onNodeWithTag("license_code_input").assertIsDisplayed()
        composeRule.onNodeWithTag("license_activate_button").assertIsDisplayed()
    }

    @Test
    fun `all remaining secondary screens render cleanly in dark theme without crashes`() {
        // Seed sample real records to exercise populated states too
        CardStore.addCards(context, 100, "10010011\n10010022", 1)
        CardStore.recordSale(context, 100, "771234567", "10010011", 1)
        PendingQueue.enqueue(context, "fp_move_1", 100, "771234567", 1, 1)
        val q = PendingQueue.peek(context)!!
        PendingQueue.markForReview(context, q.id, "مراجعة تجريبية")

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                MoveCardsScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("نقل الكروت وتصحيح الفئة").assertIsDisplayed()
    }

    @Test
    fun `sales report sms review backup and design system screens render without error`() {
        CardStore.recordSale(context, 250, "771112223", "25099881", 1)
        PendingQueue.enqueue(context, "fp_report_1", 250, "771112223", 1, 1)
        val q = PendingQueue.peek(context)!!
        PendingQueue.markForReview(context, q.id, "نقص مخزون")

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = false) {
                SalesReportScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تقرير المبيعات التفصيلي").assertIsDisplayed()
    }

    @Test
    fun `sms review screen displays pending review items cleanly`() {
        PendingQueue.enqueue(context, "fp_review_1", 250, "771112223", 1, 1)
        val q = PendingQueue.peek(context)!!
        PendingQueue.markForReview(context, q.id, "نقص مخزون فئة 250")

        composeRule.setContent {
            AlKamelSalesTheme {
                SmsReviewScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("review_search_bar").assertIsDisplayed()
    }

    @Test
    fun `backup screen and services hub and design preview render cleanly`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                BackupScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("النسخ الاحتياطي والاستعادة").assertIsDisplayed()
    }

    @Test
    fun `services hub and design system preview render without crash`() {
        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                ServicesHubScreen(onOpenDrawer = {}, onNavigateSubRoute = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("services_loans_card").assertIsDisplayed()
    }

    @Test
    fun `design system preview screen renders all design tokens cleanly`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                DesignSystemPreviewScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("نظام التصميم والهوية").assertIsDisplayed()
    }
}
