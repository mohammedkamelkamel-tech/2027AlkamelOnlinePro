package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.components.ThemeModeSegmentedToggle
import ye.alkamel.cardsender.ui.navigation.AlKamelNavigationDrawerContent
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.screens.DashboardScreen
import ye.alkamel.cardsender.ui.screens.NotificationsCenterScreen
import ye.alkamel.cardsender.ui.screens.ServicesHubScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelLightColorScheme
import ye.alkamel.cardsender.ui.theme.AmberGoldGlow
import ye.alkamel.cardsender.ui.theme.LightExtendedColors
import ye.alkamel.cardsender.ui.theme.ThemePreference
import ye.alkamel.cardsender.ui.viewmodel.DashboardUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class LightThemeContrastRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
        context.getSharedPreferences(StorageConstants.PREF_SETTINGS, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun assertContrastAtLeast(label: String, fg: Color, bg: Color, minRatio: Double = 4.5) {
        val ratio = ColorUtils.calculateContrast(fg.toArgb(), bg.toArgb())
        assertTrue(
            "Expected $label contrast >= $minRatio, but was ${"%.2f".format(ratio)}",
            ratio >= minRatio
        )
    }

    @Test
    fun `light theme palette and semantic tokens meet WCAG AA contrast requirements`() {
        val scheme = AlkamelLightColorScheme
        val ext = LightExtendedColors

        // Core neutrals: primary & secondary text on canvas, surface, recessed backgrounds
        assertContrastAtLeast("onBackground/background", scheme.onBackground, scheme.background, 10.0)
        assertContrastAtLeast("onSurface/surface", scheme.onSurface, scheme.surface, 12.0)
        assertContrastAtLeast("onSurfaceVariant/surface", scheme.onSurfaceVariant, scheme.surface, 7.0)
        assertContrastAtLeast("textMuted/surface", ext.textMuted, scheme.surface, 7.0)
        assertContrastAtLeast("textMuted/background", ext.textMuted, scheme.background, 7.0)
        assertContrastAtLeast("textMuted/recessedSurface", ext.textMuted, ext.recessedSurface, 7.0)

        // Brand & semantic text/icons on white card surface
        assertContrastAtLeast("brandBlue/surface", ext.brandBlue, scheme.surface)
        assertContrastAtLeast("brandOrange/surface", ext.brandOrange, scheme.surface)
        assertContrastAtLeast("brandRed/surface", ext.brandRed, scheme.surface)
        assertContrastAtLeast("success/surface", ext.success, scheme.surface)
        assertContrastAtLeast("warning/surface", ext.warning, scheme.surface)
        assertContrastAtLeast("danger/surface", ext.danger, scheme.surface)
        assertContrastAtLeast("info/surface", ext.info, scheme.surface)
        assertContrastAtLeast("gold/surface", ext.gold, scheme.surface)
        assertContrastAtLeast("sim1/surface", ext.sim1, scheme.surface)
        assertContrastAtLeast("sim2/surface", ext.sim2, scheme.surface)

        // Semantic badges & tinted containers
        assertContrastAtLeast("success/successContainer", ext.success, ext.successContainer)
        assertContrastAtLeast("warning/warningContainer", ext.warning, ext.warningContainer)
        assertContrastAtLeast("danger/dangerContainer", ext.danger, ext.dangerContainer)
        assertContrastAtLeast("info/infoContainer", ext.info, ext.infoContainer)
        assertContrastAtLeast("gold/goldContainer", ext.gold, ext.goldContainer)
        assertContrastAtLeast("sim1/sim1Container", ext.sim1, ext.sim1Container)
        assertContrastAtLeast("sim2/sim2Container", ext.sim2, ext.sim2Container)
        assertContrastAtLeast("BrandOrangeDeep/BrandOrangeSoft", AlkamelColors.BrandOrangeDeep, AlkamelColors.BrandOrangeSoft)
        assertContrastAtLeast("BrandBlueDeep/BrandBlueSoft", AlkamelColors.BrandBlueDeep, AlkamelColors.BrandBlueSoft)
        assertContrastAtLeast("onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer)
        assertContrastAtLeast("onSecondaryContainer/secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer)
        assertContrastAtLeast("onTertiaryContainer/tertiaryContainer", scheme.onTertiaryContainer, scheme.tertiaryContainer)
        assertContrastAtLeast("onErrorContainer/errorContainer", scheme.onErrorContainer, scheme.errorContainer)

        // White text on filled buttons / chips / badges
        assertContrastAtLeast("white/primary", Color.White, scheme.primary)
        assertContrastAtLeast("white/secondary", Color.White, scheme.secondary)
        assertContrastAtLeast("white/tertiary", Color.White, scheme.tertiary)
        assertContrastAtLeast("white/error", Color.White, scheme.error)
        assertContrastAtLeast("white/brandBlue", Color.White, ext.brandBlue)
        assertContrastAtLeast("white/brandOrange", Color.White, ext.brandOrange)
        assertContrastAtLeast("white/brandRed", Color.White, ext.brandRed)
        assertContrastAtLeast("white/success", Color.White, ext.success)

        // Light-mode wallet accents work both as text on white and as white-text chip backgrounds
        listOf("ون كاش", "جوالي", "جيب", "محفظة أخرى").forEachIndexed { idx, wallet ->
            val accent = AlkamelColors.walletAccent(wallet, fallbackIndex = idx, isDark = false)
            assertContrastAtLeast("walletAccent($wallet)/surface", accent, scheme.surface)
            assertContrastAtLeast("white/walletAccent($wallet)", Color.White, accent)
        }

        // Opaque light drawer/dock background & bright amber glow for dark hero cards
        assertEquals(1f, ext.dockSurface.alpha, 0.001f)
        assertEquals(AmberGoldGlow, ext.amberGlow)
        assertFalse(ext.isDark)
    }

    @Test
    fun `light mode navigation drawer, dashboard, services hub, and notifications render cleanly`() {
        val sampleState = DashboardUiState(
            servicesEnabled = true,
            todayDateArabic = "الجمعة، ٤ ديسمبر ٢٠٢٦"
        )
        var screenIndex by mutableStateOf(0)

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = false) {
                when (screenIndex) {
                    0 -> AlKamelNavigationDrawerContent(
                        dashboardState = sampleState,
                        isRouteSelected = { it == AppRoute.Dashboard },
                        onSelectPrimaryTab = {},
                        onNavigateSubRoute = {},
                        onOpenSmsArchive = {},
                        onOpenBatterySettings = {}
                    )
                    1 -> DashboardScreen(
                        state = sampleState,
                        listState = rememberLazyListState(),
                        onOpenDrawer = {},
                        onRefresh = {},
                        onSelectSim = {},
                        onToggleServices = {},
                        onOpenTab = {},
                        onNavigateSubRoute = {},
                        onOpenSmsArchive = {},
                        onOpenBatterySettings = {}
                    )
                    2 -> ServicesHubScreen(
                        onOpenDrawer = {},
                        onNavigateSubRoute = {},
                        alertBadgeCount = 2
                    )
                    else -> NotificationsCenterScreen(
                        onBack = {},
                        onNavigateTarget = {}
                    )
                }
            }
        }

        // 0: Navigation Drawer in Light Mode
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_theme_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_dashboard").assertIsDisplayed()
        composeRule.onNodeWithText("مظهر التطبيق").assertIsDisplayed()

        // 1: Dashboard in Light Mode
        composeRule.runOnUiThread { screenIndex = 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_theme_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("header_quick_send_button").assertIsDisplayed()

        // 2: Services Hub in Light Mode
        composeRule.runOnUiThread { screenIndex = 2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("services_theme_toggle_button").assertIsDisplayed()

        // 3: Notifications Center in Light Mode
        composeRule.runOnUiThread { screenIndex = 3 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notifications_center_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_filter_all").assertIsDisplayed()
    }

    @Test
    fun `theme mode segmented toggle switches seamlessly between dark and light and persists preference`() {
        var darkState by mutableStateOf(ThemePreference.isDarkMode(context))
        assertTrue(darkState)

        composeRule.setContent {
            AlKamelSalesTheme(
                darkTheme = darkState,
                onToggleTheme = { dark ->
                    darkState = dark
                    ThemePreference.setDarkMode(context, dark)
                }
            ) {
                ThemeModeSegmentedToggle(tag = "test_theme_toggle")
            }
        }
        composeRule.waitForIdle()

        // Switch Dark -> Light
        composeRule.onNodeWithTag("test_theme_toggle_light").performClick()
        composeRule.waitForIdle()
        assertFalse(darkState)
        assertFalse(ThemePreference.isDarkMode(context))

        // Switch Light -> Dark
        composeRule.onNodeWithTag("test_theme_toggle_dark").performClick()
        composeRule.waitForIdle()
        assertTrue(darkState)
        assertTrue(ThemePreference.isDarkMode(context))
    }
}
