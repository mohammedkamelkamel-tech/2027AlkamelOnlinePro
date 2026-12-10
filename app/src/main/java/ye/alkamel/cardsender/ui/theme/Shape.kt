package ye.alkamel.cardsender.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val AlKamelShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(AlkamelDimens.CardCornerSmall),   // 14dp
    medium = RoundedCornerShape(AlkamelDimens.CardCornerMedium), // 18dp
    large = RoundedCornerShape(AlkamelDimens.CardCornerLarge),   // 24dp
    extraLarge = RoundedCornerShape(AlkamelDimens.PillCorner)    // 50dp
)

val AlkamelShapes = AlKamelShapes
