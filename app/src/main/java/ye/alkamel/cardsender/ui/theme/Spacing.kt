package ye.alkamel.cardsender.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Reference Bento Grid dimensions matching «الكامل مبيعات» visual specification.
 */
object AlkamelDimens {
    val CardCornerLarge: Dp = 24.dp
    val CardCornerMedium: Dp = 18.dp
    val CardCornerSmall: Dp = 14.dp
    val PillCorner: Dp = 50.dp
    val ScreenPadding: Dp = 16.dp
    val GridSpacing: Dp = 12.dp
}

/**
 * Unified Spacing, Bento Radius & Accessibility Dimension Tokens for «الكامل-مبيعات».
 */
object AlKamelSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = AlkamelDimens.GridSpacing // 12.dp
    val md = AlkamelDimens.ScreenPadding // 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp

    // Layout Semantic Rhythm
    val screenHorizontal = AlkamelDimens.ScreenPadding // 16.dp
    val screenVertical = 12.dp
    val sectionGap = 18.dp
    val itemGap = AlkamelDimens.GridSpacing // 12.dp
    val cardPadding = 16.dp
    val cardPaddingCompact = 12.dp
}

object AlKamelRadius {
    val xs = 10.dp
    val sm = AlkamelDimens.CardCornerSmall   // 14.dp
    val md = AlkamelDimens.CardCornerMedium  // 18.dp
    val lg = AlkamelDimens.CardCornerMedium  // 18.dp
    val xl = AlkamelDimens.CardCornerLarge   // 24.dp
    val pill = AlkamelDimens.PillCorner      // 50.dp
}

object AlKamelSizes {
    val minTouchTarget = 48.dp
    val buttonHeight = 52.dp
    val buttonHeightCompact = 44.dp
    val iconBoxSmall = 36.dp
    val iconBoxMedium = 44.dp
    val iconBoxLarge = 56.dp
    val iconSmall = 18.dp
    val iconMedium = 22.dp
    val iconLarge = 28.dp
    val cardStroke = 1.dp
}
