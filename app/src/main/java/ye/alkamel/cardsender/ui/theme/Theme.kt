package ye.alkamel.cardsender.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Immutable
data class AlKamelExtendedColors(
    val success: Color,
    val successContainer: Color,
    val successStroke: Color,
    val warning: Color,
    val warningContainer: Color,
    val warningStroke: Color,
    val danger: Color,
    val dangerContainer: Color,
    val dangerStroke: Color,
    val info: Color,
    val infoContainer: Color,
    val infoStroke: Color,
    val gold: Color,
    val goldContainer: Color,
    val sim1: Color,
    val sim1Container: Color,
    val sim2: Color,
    val sim2Container: Color,
    val surfaceSubtle: Color,
    val surfaceElevated: Color,
    val recessedSurface: Color,
    val bevelTop: Color,
    val bevelBottom: Color,
    val cardBorder: Color,
    val cardBorderStrong: Color,
    val textMuted: Color,
    val heroStart: Color,
    val heroEnd: Color,
    // Tri-Color 3D Bento & Surface Tokens
    val canvasTop: Color,
    val canvasMid: Color,
    val canvasBottom: Color,
    val dockSurface: Color,
    val amberStart: Color,
    val amberEnd: Color,
    val amberGlow: Color,
    val brandBlue: Color,
    val brandOrange: Color,
    val brandRed: Color,
    val isDark: Boolean
)

internal val LightExtendedColors = AlKamelExtendedColors(
    success = StatusSuccessLight,
    successContainer = StatusSuccessBgLight,
    successStroke = StatusSuccessStrokeLight,
    warning = StatusWarningLight,
    warningContainer = StatusWarningBgLight,
    warningStroke = StatusWarningStrokeLight,
    danger = StatusDangerLight,
    dangerContainer = StatusDangerBgLight,
    dangerStroke = StatusDangerStrokeLight,
    info = StatusInfoLight,
    infoContainer = StatusInfoBgLight,
    infoStroke = StatusInfoStrokeLight,
    gold = AlkamelColors.BrandOrangeLightText,
    goldContainer = AlkamelColors.BrandOrangeSoft,
    sim1 = Sim1AccentLight,
    sim1Container = Sim1BgLight,
    sim2 = Sim2AccentLight,
    sim2Container = Sim2BgLight,
    surfaceSubtle = LightSurfaceSubtle,
    surfaceElevated = AlkamelColors.LightSurfaceElevated,
    recessedSurface = AlkamelColors.LightRecessed,
    bevelTop = AlkamelColors.LightBevelTop,
    bevelBottom = AlkamelColors.LightBevelBottom,
    cardBorder = AlkamelColors.LightBorder,
    cardBorderStrong = LightOutlineStrong,
    textMuted = AlkamelColors.LightTextSecondary,
    heroStart = Color(0xFF172554),
    heroEnd = AlkamelColors.BrandBlue,
    canvasTop = AlkamelColors.LightBackground,
    canvasMid = AlkamelColors.LightBackground,
    canvasBottom = Color(0xFFE2E8F0),
    dockSurface = AlkamelColors.LightDockBg,
    amberStart = AlkamelColors.BrandOrangeBright,
    amberEnd = AlkamelColors.BrandOrange,
    amberGlow = AmberGoldGlow,
    brandBlue = AlkamelColors.BrandBlue,
    brandOrange = AlkamelColors.BrandOrangeLightText,
    brandRed = AlkamelColors.BrandRedLightText,
    isDark = false
)

private val DarkExtendedColors = AlKamelExtendedColors(
    success = StatusSuccessDark,
    successContainer = StatusSuccessBgDark,
    successStroke = StatusSuccessStrokeDark,
    warning = StatusWarningDark,
    warningContainer = StatusWarningBgDark,
    warningStroke = StatusWarningStrokeDark,
    danger = StatusDangerDark,
    dangerContainer = StatusDangerBgDark,
    dangerStroke = StatusDangerStrokeDark,
    info = StatusInfoDark,
    infoContainer = StatusInfoBgDark,
    infoStroke = StatusInfoStrokeDark,
    gold = AlkamelColors.BrandOrangeBright,
    goldContainer = BrandGoldContainerDark,
    sim1 = Sim1AccentDark,
    sim1Container = Sim1BgDark,
    sim2 = Sim2AccentDark,
    sim2Container = Sim2BgDark,
    surfaceSubtle = DarkSurfaceSubtle,
    surfaceElevated = AlkamelColors.DarkSurfaceElevated,
    recessedSurface = AlkamelColors.DarkRecessed,
    bevelTop = AlkamelColors.DarkBevelTop,
    bevelBottom = AlkamelColors.DarkBevelBottom,
    cardBorder = AlkamelColors.DarkBorder,
    cardBorderStrong = DarkOutlineStrong,
    textMuted = AlkamelColors.DarkTextSecondary,
    heroStart = Color(0xFF172554),
    heroEnd = AlkamelColors.BrandBlue,
    canvasTop = AlkamelColors.DarkBackground,
    canvasMid = MidnightCanvasMid,
    canvasBottom = MidnightCanvasBottom,
    dockSurface = AlkamelColors.DarkDockBg,
    amberStart = AlkamelColors.BrandOrangeBright,
    amberEnd = AlkamelColors.BrandOrange,
    amberGlow = AmberGoldGlow,
    brandBlue = AlkamelColors.BrandBlueBright,
    brandOrange = AlkamelColors.BrandOrangeBright,
    brandRed = AlkamelColors.BrandRed,
    isDark = true
)

val LocalAlKamelColors = staticCompositionLocalOf { DarkExtendedColors }

private val AlkamelDarkColorScheme: ColorScheme = darkColorScheme(
    primary = AlkamelColors.BrandBlueBright,
    onPrimary = Color.White,
    primaryContainer = AlkamelColors.BrandBlue,
    onPrimaryContainer = Color.White,
    secondary = AlkamelColors.BrandOrangeBright,
    onSecondary = Color.White,
    secondaryContainer = AlkamelColors.BrandOrange,
    onSecondaryContainer = Color.White,
    tertiary = AlkamelColors.BrandRed,
    onTertiary = Color.White,
    tertiaryContainer = AlkamelColors.BrandRedDark,
    onTertiaryContainer = Color.White,
    background = AlkamelColors.DarkBackground,
    onBackground = AlkamelColors.DarkTextPrimary,
    surface = AlkamelColors.DarkSurface,
    onSurface = AlkamelColors.DarkTextPrimary,
    surfaceVariant = AlkamelColors.DarkSurfaceElevated,
    onSurfaceVariant = AlkamelColors.DarkTextSecondary,
    outline = AlkamelColors.DarkBorder,
    outlineVariant = AlkamelColors.DarkBorder,
    error = AlkamelColors.BrandRed,
    onError = Color.White,
    errorContainer = StatusDangerBgDark,
    onErrorContainer = AlkamelColors.BrandRedSoft
)

internal val AlkamelLightColorScheme: ColorScheme = lightColorScheme(
    primary = AlkamelColors.BrandBlue,
    onPrimary = Color.White,
    primaryContainer = AlkamelColors.BrandBlueSoft,
    onPrimaryContainer = AlkamelColors.BrandBlueDeep,
    secondary = AlkamelColors.BrandOrangeLightText,
    onSecondary = Color.White,
    secondaryContainer = AlkamelColors.BrandOrangeSoft,
    onSecondaryContainer = AlkamelColors.BrandOrangeDeep,
    tertiary = AlkamelColors.BrandRedLightText,
    onTertiary = Color.White,
    tertiaryContainer = AlkamelColors.BrandRedSoft,
    onTertiaryContainer = AlkamelColors.BrandRedDark,
    background = AlkamelColors.LightBackground,
    onBackground = AlkamelColors.LightTextPrimary,
    surface = AlkamelColors.LightSurface,
    onSurface = AlkamelColors.LightTextPrimary,
    surfaceVariant = AlkamelColors.LightRecessed,
    onSurfaceVariant = AlkamelColors.LightTextSecondary,
    outline = AlkamelColors.LightBorder,
    outlineVariant = LightOutlineStrong,
    error = AlkamelColors.BrandRedLightText,
    onError = Color.White,
    errorContainer = AlkamelColors.BrandRedSoft,
    onErrorContainer = AlkamelColors.BrandRedDark
)

@Composable
fun bentoCardColors(
    darkTheme: Boolean = AlKamelTheme.colors.isDark,
    accentColor: Color? = null
): CardColors {
    val container = when {
        accentColor != null && darkTheme -> accentColor.copy(alpha = 0.14f)
        accentColor != null && !darkTheme -> accentColor.copy(alpha = 0.09f)
        darkTheme -> AlkamelColors.DarkSurface
        else -> AlkamelColors.LightSurface
    }
    val content = if (darkTheme) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary
    return CardDefaults.cardColors(
        containerColor = container,
        contentColor = content
    )
}

@Composable
fun bentoCardBorder(
    darkTheme: Boolean = AlKamelTheme.colors.isDark,
    accentColor: Color? = null
): BorderStroke {
    val borderColor = accentColor?.copy(alpha = if (darkTheme) 0.45f else 0.52f)
        ?: if (darkTheme) AlkamelColors.DarkBorder else AlkamelColors.LightBorder
    return BorderStroke(width = if (!darkTheme && accentColor != null) 1.5.dp else 1.dp, color = borderColor)
}

@Composable
fun primaryActionButtonColors(accentColor: Color = AlkamelColors.BrandBlueBright): ButtonColors {
    return ButtonDefaults.buttonColors(
        containerColor = accentColor,
        contentColor = Color.White
    )
}

/**
 * «الكامل-مبيعات» 3D Tri-Color (Crimson Red / Royal Blue / Vibrant Orange) + Bento Theme.
 * Defaults to Dark Mode (#090D16) with complete Light Mode (#F4F6FA) support and RTL enforcement.
 */
@Composable
fun AlKamelSalesTheme(
    darkTheme: Boolean = true,
    onToggleTheme: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AlkamelDarkColorScheme else AlkamelLightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val existingController = LocalThemeModeController.current
    val controller = if (onToggleTheme != null) {
        ThemeModeController(isDark = darkTheme, onToggle = onToggleTheme)
    } else {
        existingController.copy(isDark = darkTheme)
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalAlKamelColors provides extendedColors,
        LocalThemeModeController provides controller
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AlKamelTypography,
            shapes = AlKamelShapes,
            content = content
        )
    }
}

@Composable
fun AlkamelSalesTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) = AlKamelSalesTheme(darkTheme = darkTheme, content = content)

object AlKamelTheme {
    val colors: AlKamelExtendedColors
        @Composable get() = LocalAlKamelColors.current
}
