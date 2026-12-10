package ye.alkamel.cardsender.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens

/**
 * Standard 3D Bento Card backed by `.surface-3d` beveled gradient, elevation shadow,
 * optional RTL right accent bar, and optional 3D perspective tilt.
 */
@Composable
fun AlKamelCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tag: String = "",
    accentColor: Color? = null,
    accentRightBarColor: Color? = null,
    enableTilt: Boolean = false,
    cornerRadius: Dp = AlkamelDimens.CardCornerMedium,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface3D(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = cornerRadius,
        accentBorderColor = accentColor,
        accentRightBarColor = accentRightBarColor,
        enableTilt = enableTilt,
        contentPadding = PaddingValues(AlKamelSpacing.cardPadding),
        onClick = onClick,
        tag = tag,
        content = content
    )
}

/**
 * Large 3D Hero Surface matching `.hero-card-3d` (26.dp corners, interactive 3D tilt, specular bevel).
 */
@Composable
fun AlKamelHeroCard(
    modifier: Modifier = Modifier,
    brush: Brush = AlkamelColors.ExecutiveHeroGradient,
    enableTilt: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    HeroCard3D(
        modifier = modifier,
        brush = brush,
        cornerRadius = 26.dp,
        enableTilt = enableTilt,
        contentPadding = PaddingValues(AlKamelSpacing.lg),
        content = content
    )
}

/**
 * 3D Bento List Item card backed by `.surface-3d` for consistent depth across all operational lists.
 */
@Composable
fun AlKamelListItem(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    leadingIcon: ImageVector? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    trailingBadgeLabel: String? = null,
    trailingBadgeTone: BadgeTone = BadgeTone.NEUTRAL,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    tag: String = ""
) {
    val ext = AlKamelTheme.colors
    Surface3D(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = AlkamelDimens.CardCornerMedium,
        elevation = 6.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
        tag = tag
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier
                        .size(AlKamelSizes.iconBoxMedium)
                        .clip(RoundedCornerShape(AlkamelDimens.CardCornerSmall))
                        .background(accentColor.copy(alpha = if (ext.isDark) 0.18f else 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(AlKamelSizes.iconMedium)
                    )
                }
                Spacer(modifier = Modifier.width(AlKamelSpacing.sm))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!meta.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!trailingBadgeLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(AlKamelSpacing.xs))
                AlKamelBadge(label = trailingBadgeLabel, tone = trailingBadgeTone, showDot = false)
            }
            if (showChevron) {
                Spacer(modifier = Modifier.width(AlKamelSpacing.xxs))
                Icon(
                    imageVector = AlKamelIcons.Chevron,
                    contentDescription = null,
                    tint = ext.textMuted,
                    modifier = Modifier.size(AlKamelSizes.iconMedium)
                )
            }
        }
    }
}
