package ye.alkamel.cardsender.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ============================================================================
// «الكامل-مبيعات» — 3D Bento Tri-Color (Crimson Red / Royal Blue / Vibrant Orange)
// Dark Default (#090D16 / #111827 / #1E293B / #0B1120 / #283548)
// Light Mode   (#F4F6FA / #FFFFFF / #F8FAFC / #E2E8F0 / #CBD5E1)
// ============================================================================

/**
 * Primary Tri-Color 3D Identity & Gradient Registry matching the interactive 3D reference.
 */
object AlkamelColors {
    // Crimson Red — Critical Alerts, Delete/Confirm Borders & Jaib (جيب)
    val BrandRed = Color(0xFFE11D48)
    val BrandRedLightText = Color(0xFFBE123C)   // Rose 700 — 6.4:1 on white, 5.4:1 on BrandRedSoft
    val BrandRedDark = Color(0xFF9F1239)
    val BrandRedSoft = Color(0xFFFFE4E6)
    val BrandRedSoftDark = Color(0x29E11D48) // rgba(225, 29, 72, 0.16)

    // Royal Blue — Primary Identity, Active Filters, Reports & Jawali (جوالي)
    val BrandBlue = Color(0xFF1D4ED8)           // Blue 700 — 6.7:1 on white, 5.4:1 on BrandBlueSoft
    val BrandBlueBright = Color(0xFF2563EB)
    val BrandBlueDeep = Color(0xFF1E3A8A)
    val BrandBlueSoft = Color(0xFFDBEAFE)
    val BrandBlueSoftDark = Color(0x2E2563EB) // rgba(37, 99, 235, 0.18)

    // Vibrant Orange — Quick Actions, Active Nav Pill, Sales Chart & OneCash (ون كاش)
    val BrandOrange = Color(0xFFEA580C)
    val BrandOrangeLightText = Color(0xFFC2410C) // Orange 700 — 5.2:1 on white, 4.57:1 on BrandOrangeSoft
    val BrandOrangeDeep = Color(0xFF9A3412)      // Orange 800 — 7.3:1 on white, 6.45:1 on BrandOrangeSoft
    val BrandOrangeBright = Color(0xFFF97316)
    val BrandOrangeSoft = Color(0xFFFFEDD5)
    val BrandOrangeSoftDark = Color(0x2EF97316) // rgba(249, 115, 22, 0.18)

    // Dark Mode Neutrals (Default)
    val DarkBackground = Color(0xFF090D16)
    val DarkSurface = Color(0xFF111827)
    val DarkSurfaceElevated = Color(0xFF1E293B)
    val DarkRecessed = Color(0xFF0B1120)
    val DarkBorder = Color(0xFF283548)
    val DarkTextPrimary = Color(0xFFF8FAFC)
    val DarkTextSecondary = Color(0xFF94A3B8)
    val DarkDockBg = Color(0xF0111827)
    val DarkBevelTop = Color(0x21FFFFFF)    // rgba(255, 255, 255, 0.13)
    val DarkBevelBottom = Color(0xAD000000) // rgba(0, 0, 0, 0.68)

    // Light Mode Neutrals (High-Contrast Daylight Surfaces & Crisp Borders)
    val LightBackground = Color(0xFFEDF2F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceElevated = Color(0xFFFFFFFF)
    val LightRecessed = Color(0xFFE2E8F0)
    val LightBorder = Color(0xFFB8C4D4)
    val LightTextPrimary = Color(0xFF0F172A)
    val LightTextSecondary = Color(0xFF334155) // Slate 700 — 10.0:1 on white, 7.9:1 on LightRecessed
    val LightDockBg = Color(0xFFFFFFFF)
    val LightBevelTop = Color(0xF2FFFFFF)    // rgba(255, 255, 255, 0.95)
    val LightBevelBottom = Color(0x2E0F172A) // rgba(15, 23, 42, 0.18)

    // Signature Tri-Color 3D Gradients
    val TriColorGradient = Brush.linearGradient(
        colors = listOf(BrandRed, BrandOrangeBright, BrandBlueBright)
    )
    val ExecutiveHeroGradient = Brush.linearGradient(
        colorStops = arrayOf(
            0.00f to BrandRed,
            0.48f to BrandOrange,
            1.00f to BrandBlue
        ),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val OrangeRed3DGradient = Brush.linearGradient(
        colors = listOf(BrandOrangeBright, BrandRed),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val RoyalBlue3DGradient = Brush.linearGradient(
        colors = listOf(BrandBlueBright, BrandBlue),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val ProfileAvatar3DGradient = Brush.linearGradient(
        colors = listOf(BrandOrangeBright, BrandBlueBright),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val BlueHeroGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF172554), BrandBlue, BrandBlueBright)
    )
    val RedWalletGradient = Brush.linearGradient(
        colors = listOf(BrandRedDark, BrandRed),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val OrangeWalletGradient = Brush.linearGradient(
        colors = listOf(BrandOrange, BrandOrangeBright),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )
    val BlueWalletGradient = Brush.linearGradient(
        colors = listOf(BrandBlue, BrandBlueBright),
        start = Offset(0f, 0f),
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )

    /**
     * Exact wallet color identity from the interactive 3D reference:
     * - ون كاش (OneCash) -> Vibrant Orange (#F97316 dark / #C2410C light)
     * - جوالي (Jawali)  -> Royal Blue     (#2563EB dark / #1D4ED8 light)
     * - جيب (Jaib)      -> Crimson Red    (#E11D48 dark / #BE123C light)
     * - Other wallets   -> Deterministic rotation across Orange / Blue / Red
     */
    fun walletAccent(name: String, fallbackIndex: Int = 0, isDark: Boolean = true): Color {
        val orange = if (isDark) BrandOrangeBright else BrandOrangeLightText
        val blue = if (isDark) BrandBlueBright else BrandBlue
        val red = if (isDark) BrandRed else BrandRedLightText
        val n = name.lowercase()
        return when {
            n.contains("ون كاش") || n.contains("ونكاش") || n.contains("one") -> orange
            n.contains("جوال") || n.contains("jawali") -> blue
            n.contains("جيب") || n.contains("jaib") -> red
            n.contains("بيي") || n.contains("بيو") || n.contains("pay") || n.contains("you") -> blue
            else -> when (fallbackIndex % 3) {
                0 -> orange
                1 -> blue
                else -> red
            }
        }
    }

    fun walletGradient(name: String, fallbackIndex: Int = 0): Brush {
        val n = name.lowercase()
        return when {
            n.contains("ون كاش") || n.contains("ونكاش") || n.contains("one") -> OrangeWalletGradient
            n.contains("جوال") || n.contains("jawali") -> BlueWalletGradient
            n.contains("جيب") || n.contains("jaib") -> RedWalletGradient
            n.contains("بيي") || n.contains("بيو") || n.contains("pay") || n.contains("you") -> BlueWalletGradient
            else -> when (fallbackIndex % 3) {
                0 -> OrangeWalletGradient
                1 -> BlueWalletGradient
                else -> RedWalletGradient
            }
        }
    }
}

// ============================================================================
// Legacy-Compatible Semantic Aliases mapped directly to the 3D Tri-Color System
// ============================================================================

val MidnightCanvasTop = AlkamelColors.DarkBackground
val MidnightCanvasMid = Color(0xFF0C1220)
val MidnightCanvasBottom = Color(0xFF0F172A)

val BrandNavy = AlkamelColors.BrandBlue
val BrandNavyDeep = Color(0xFF172554)
val BrandNavyMid = Color(0xFF1E3A8A)
val BrandNavyLight = AlkamelColors.BrandBlueBright
val BrandNavyContainer = AlkamelColors.DarkSurfaceElevated

val AmberGoldStart = AlkamelColors.BrandOrangeBright
val AmberGoldMid = AlkamelColors.BrandOrange
val AmberGoldEnd = Color(0xFFC2410C)
val AmberGoldGlow = Color(0xFFFCD34D)
val AmberGoldContainerDark = Color(0xFF3A1F0D)

val BrandCyan = AlkamelColors.BrandBlue
val BrandCyanBright = AlkamelColors.BrandBlueBright
val BrandCyanContainer = AlkamelColors.BrandBlueSoft

val BrandGold = AlkamelColors.BrandOrange
val BrandGoldBright = AlkamelColors.BrandOrangeBright
val BrandGoldContainer = AlkamelColors.BrandOrangeSoft
val BrandGoldContainerDark = Color(0xFF3A1F0D)

val DarkBackground = AlkamelColors.DarkBackground
val DarkSurface = AlkamelColors.DarkSurface
val DarkSurfaceSubtle = Color(0xFF162033)
val DarkSurfaceVariant = AlkamelColors.DarkSurfaceElevated
val DarkDockSurface = AlkamelColors.DarkDockBg
val DarkOutline = AlkamelColors.DarkBorder
val DarkOutlineStrong = Color(0xFF334155)
val DarkOnSurface = AlkamelColors.DarkTextPrimary
val DarkOnSurfaceSecondary = AlkamelColors.DarkTextSecondary
val DarkOnSurfaceMuted = Color(0xFF94A3B8)

val LightBackground = AlkamelColors.LightBackground
val LightSurface = AlkamelColors.LightSurface
val LightSurfaceSubtle = Color(0xFFF1F5F9)
val LightSurfaceVariant = AlkamelColors.LightRecessed
val LightOutline = AlkamelColors.LightBorder
val LightOutlineStrong = Color(0xFF7B8CA3)
val LightOnSurface = AlkamelColors.LightTextPrimary
val LightOnSurfaceSecondary = AlkamelColors.LightTextSecondary
val LightOnSurfaceMuted = AlkamelColors.LightTextSecondary

// Harmonized Tri-Color KPI Card Gradients
val KpiEmeraldStart = Color(0xFF047857)
val KpiEmeraldEnd = Color(0xFF064E3B)
val KpiEmeraldAccent = Color(0xFF34D399)

val KpiVioletStart = Color(0xFF1E40AF)
val KpiVioletEnd = Color(0xFF172554)
val KpiVioletAccent = Color(0xFF60A5FA)

val KpiSapphireStart = AlkamelColors.BrandBlueBright
val KpiSapphireEnd = AlkamelColors.BrandBlue
val KpiSapphireAccent = Color(0xFF93C5FD)

val KpiAmberStart = AlkamelColors.BrandOrangeBright
val KpiAmberEnd = AlkamelColors.BrandOrange
val KpiAmberAccent = Color(0xFFFDBA74)

val KpiRoseStart = AlkamelColors.BrandRed
val KpiRoseEnd = AlkamelColors.BrandRedDark
val KpiRoseAccent = Color(0xFFFDA4AF)

val KpiIndigoStart = AlkamelColors.BrandBlue
val KpiIndigoEnd = Color(0xFF172554)
val KpiIndigoAccent = Color(0xFF93C5FD)

// Semantic Status — Success (Emerald 700 in Light Mode: 5.48:1 on white, 5.10:1 on #ECFDF5)
val StatusSuccessLight = Color(0xFF047857)
val StatusSuccessBgLight = Color(0xFFECFDF5)
val StatusSuccessStrokeLight = Color(0xFF34D399)
val StatusSuccessDark = Color(0xFF34D399)
val StatusSuccessBgDark = Color(0xFF062C22)
val StatusSuccessStrokeDark = Color(0xFF0F5E48)

// Semantic Status — Warning (Orange 700 in Light Mode: 5.18:1 on white, 4.57:1 on #FFEDD5)
val StatusWarningLight = AlkamelColors.BrandOrangeLightText
val StatusWarningBgLight = AlkamelColors.BrandOrangeSoft
val StatusWarningStrokeLight = Color(0xFFFB923C)
val StatusWarningDark = AlkamelColors.BrandOrangeBright
val StatusWarningBgDark = Color(0xFF381E0B)
val StatusWarningStrokeDark = Color(0xFF7C2D12)

// Semantic Status — Danger (Rose 700 in Light Mode: 6.42:1 on white, 5.39:1 on #FFE4E6)
val StatusDangerLight = AlkamelColors.BrandRedLightText
val StatusDangerBgLight = AlkamelColors.BrandRedSoft
val StatusDangerStrokeLight = Color(0xFFFB7185)
val StatusDangerDark = Color(0xFFFB7185)
val StatusDangerBgDark = Color(0xFF3B0D1B)
val StatusDangerStrokeDark = AlkamelColors.BrandRedDark

// Semantic Status — Info (Blue 700 in Light Mode: 6.70:1 on white, 5.41:1 on #DBEAFE)
val StatusInfoLight = AlkamelColors.BrandBlue
val StatusInfoBgLight = AlkamelColors.BrandBlueSoft
val StatusInfoStrokeLight = Color(0xFF60A5FA)
val StatusInfoDark = Color(0xFF60A5FA)
val StatusInfoBgDark = Color(0xFF122347)
val StatusInfoStrokeDark = AlkamelColors.BrandBlue

// Dual-SIM Semantic Accents (Royal Blue vs Deep Burnt Orange in Light Mode)
val Sim1AccentLight = AlkamelColors.BrandBlue
val Sim1BgLight = AlkamelColors.BrandBlueSoft
val Sim1AccentDark = AlkamelColors.BrandBlueBright
val Sim1BgDark = Color(0xFF13254D)

val Sim2AccentLight = AlkamelColors.BrandOrangeLightText
val Sim2BgLight = AlkamelColors.BrandOrangeSoft
val Sim2AccentDark = AlkamelColors.BrandOrangeBright
val Sim2BgDark = Color(0xFF3A1E0C)
