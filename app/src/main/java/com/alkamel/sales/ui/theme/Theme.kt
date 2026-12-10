package com.alkamel.sales.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object AlkamelColors {
    val BrandRed = Color(0xFFE11D48)
    val BrandRedDark = Color(0xFF9F1239)
    val BrandRedSoft = Color(0xFFFFE4E6)

    val BrandBlue = Color(0xFF1D4ED8)
    val BrandBlueBright = Color(0xFF2563EB)
    val BrandBlueSoft = Color(0xFFDBEAFE)

    val BrandOrange = Color(0xFFEA580C)
    val BrandOrangeBright = Color(0xFFF97316)
    val BrandOrangeSoft = Color(0xFFFFEDD5)

    val DarkBackground = Color(0xFF090D16)
    val DarkSurface = Color(0xFF111827)
    val DarkSurfaceElevated = Color(0xFF1E293B)
    val DarkBorder = Color(0xFF283548)
    val DarkTextPrimary = Color(0xFFF8FAFC)
    val DarkTextSecondary = Color(0xFF94A3B8)

    val LightBackground = Color(0xFFEDF2F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceElevated = Color(0xFFFFFFFF)
    val LightBorder = Color(0xFFB8C4D4)
    val LightTextPrimary = Color(0xFF0F172A)
    val LightTextSecondary = Color(0xFF334155)

    val TriColorGradient = Brush.horizontalGradient(
        colors = listOf(BrandRed, BrandOrange, BrandBlue)
    )
    val BlueHeroGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF172554), BrandBlue, Color(0xFF1E40AF))
    )
    val RedWalletGradient = Brush.linearGradient(
        colors = listOf(BrandRedDark, BrandRed)
    )
    val OrangeWalletGradient = Brush.linearGradient(
        colors = listOf(BrandOrange, BrandOrangeBright)
    )
    val BlueWalletGradient = Brush.linearGradient(
        colors = listOf(BrandBlue, BrandBlueBright)
    )
}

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
    outlineVariant = AlkamelColors.DarkBorder
)

private val AlkamelLightColorScheme: ColorScheme = lightColorScheme(
    primary = AlkamelColors.BrandBlue,
    onPrimary = Color.White,
    primaryContainer = AlkamelColors.BrandBlueSoft,
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFFC2410C),
    onSecondary = Color.White,
    secondaryContainer = AlkamelColors.BrandOrangeSoft,
    onSecondaryContainer = Color(0xFF9A3412),
    tertiary = Color(0xFFBE123C),
    onTertiary = Color.White,
    tertiaryContainer = AlkamelColors.BrandRedSoft,
    onTertiaryContainer = AlkamelColors.BrandRedDark,
    background = AlkamelColors.LightBackground,
    onBackground = AlkamelColors.LightTextPrimary,
    surface = AlkamelColors.LightSurface,
    onSurface = AlkamelColors.LightTextPrimary,
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = AlkamelColors.LightTextSecondary,
    outline = AlkamelColors.LightBorder,
    outlineVariant = Color(0xFF7B8CA3)
)

val AlkamelFontFamily: FontFamily = FontFamily.SansSerif

val AlkamelTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = AlkamelFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

object AlkamelDimens {
    val CardCornerLarge: Dp = 24.dp
    val CardCornerMedium: Dp = 18.dp
    val CardCornerSmall: Dp = 14.dp
    val PillCorner: Dp = 50.dp
    val ScreenPadding: Dp = 16.dp
    val GridSpacing: Dp = 12.dp
}

val AlkamelShapes = Shapes(
    small = RoundedCornerShape(AlkamelDimens.CardCornerSmall),
    medium = RoundedCornerShape(AlkamelDimens.CardCornerMedium),
    large = RoundedCornerShape(AlkamelDimens.CardCornerLarge),
    extraLarge = RoundedCornerShape(AlkamelDimens.PillCorner)
)

@Composable
fun bentoCardColors(
    darkTheme: Boolean,
    accentColor: Color? = null
): CardColors {
    val container = when {
        accentColor != null && darkTheme -> accentColor.copy(alpha = 0.14f)
        accentColor != null && !darkTheme -> accentColor.copy(alpha = 0.08f)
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
    darkTheme: Boolean,
    accentColor: Color? = null
): BorderStroke {
    val borderColor = accentColor?.copy(alpha = if (darkTheme) 0.45f else 0.30f)
        ?: if (darkTheme) AlkamelColors.DarkBorder else AlkamelColors.LightBorder
    return BorderStroke(width = 1.dp, color = borderColor)
}

@Composable
fun primaryActionButtonColors(accentColor: Color = AlkamelColors.BrandBlue): ButtonColors {
    return ButtonDefaults.buttonColors(
        containerColor = accentColor,
        contentColor = Color.White
    )
}

@Composable
fun AlkamelSalesTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AlkamelDarkColorScheme else AlkamelLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AlkamelTypography,
        shapes = AlkamelShapes,
        content = content
    )
}
