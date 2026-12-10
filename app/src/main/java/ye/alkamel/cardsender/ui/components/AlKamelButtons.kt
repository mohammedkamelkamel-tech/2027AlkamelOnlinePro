package ye.alkamel.cardsender.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSizes
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.LocalThemeModeController
import ye.alkamel.cardsender.ui.theme.pressScale

/**
 * Primary 3D Gradient CTA Button matching `.btn-3d-orange-red` (or Royal Blue via [accentBrush]).
 */
@Composable
fun AlKamelPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    accentBrush: Brush = AlkamelColors.OrangeRed3DGradient,
    tag: String = ""
) {
    val ext = AlKamelTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val active = enabled && !loading
    val shape = RoundedCornerShape(AlkamelDimens.CardCornerMedium)
    val disabledBg = ext.recessedSurface
    val gradient = if (active) {
        accentBrush
    } else {
        Brush.horizontalGradient(listOf(disabledBg, disabledBg))
    }

    Button(
        onClick = onClick,
        enabled = active,
        interactionSource = interactionSource,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = ext.textMuted
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .heightIn(min = AlKamelSizes.buttonHeight)
            .pressScale(interactionSource)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = AlKamelSizes.buttonHeight)
                .shadow(
                    elevation = if (active) 9.dp else 0.dp,
                    shape = shape,
                    ambientColor = AlkamelColors.BrandRed.copy(alpha = 0.45f),
                    spotColor = AlkamelColors.BrandRed.copy(alpha = 0.45f)
                )
                .clip(shape)
                .background(gradient)
                .border(
                    width = 1.dp,
                    color = if (active) Color.White.copy(alpha = 0.24f) else ext.cardBorderStrong,
                    shape = shape
                )
                .drawWithContent {
                    drawContent()
                    if (active) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.36f),
                            start = Offset(12.dp.toPx(), 1.dp.toPx()),
                            end = Offset(size.width - 12.dp.toPx(), 1.dp.toPx()),
                            strokeWidth = 1.4.dp.toPx()
                        )
                        drawLine(
                            color = Color.Black.copy(alpha = 0.26f),
                            start = Offset(12.dp.toPx(), size.height - 1.dp.toPx()),
                            end = Offset(size.width - 12.dp.toPx(), size.height - 1.dp.toPx()),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(AlKamelSizes.iconSmall)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun AlKamelSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tag: String = ""
) {
    val ext = AlKamelTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(AlkamelDimens.CardCornerMedium),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (ext.isDark) ext.surfaceElevated else ext.surfaceSubtle,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, if (ext.isDark) ext.cardBorder else ext.cardBorderStrong),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = modifier
            .heightIn(min = AlKamelSizes.minTouchTarget)
            .pressScale(interactionSource)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ext.brandBlue,
                modifier = Modifier.size(AlKamelSizes.iconSmall)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AlKamelOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tag: String = ""
) {
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(AlkamelDimens.CardCornerMedium),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, AlKamelTheme.colors.cardBorderStrong),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = modifier
            .heightIn(min = AlKamelSizes.minTouchTarget)
            .pressScale(interactionSource)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AlKamelSizes.iconSmall)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AlKamelDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tag: String = ""
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(AlkamelDimens.CardCornerMedium),
        colors = ButtonDefaults.buttonColors(
            containerColor = AlKamelTheme.colors.brandRed,
            contentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
        modifier = modifier
            .heightIn(min = AlKamelSizes.minTouchTarget)
            .pressScale(interactionSource)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AlKamelSizes.iconSmall)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AlKamelIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    tag: String = ""
) {
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalIconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = containerColor,
            contentColor = tint
        ),
        modifier = modifier
            .defaultMinSize(minWidth = AlKamelSizes.minTouchTarget, minHeight = AlKamelSizes.minTouchTarget)
            .pressScale(interactionSource, pressedScale = 0.92f)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(AlKamelSizes.iconMedium)
        )
    }
}

/**
 * 3D Segmented Dark / Light mode pill toggle matching the HTML reference:
 * Active Dark -> `btn-3d-royal-blue`, Active Light -> `btn-3d-orange-red`.
 */
@Composable
fun ThemeModeSegmentedToggle(
    modifier: Modifier = Modifier,
    tag: String = "theme_mode_toggle"
) {
    val controller = LocalThemeModeController.current
    val isDark = controller.isDark

    Surface3D(
        modifier = modifier,
        cornerRadius = 18.dp,
        elevation = 6.dp,
        contentPadding = PaddingValues(4.dp),
        tag = tag
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThemeModeOptionPill3D(
                label = "الوضع الداكن",
                icon = AlKamelIcons.DarkMode,
                selected = isDark,
                variant = Button3DVariant.ROYAL_BLUE,
                tag = "${tag}_dark",
                onClick = { if (!isDark) controller.onToggle(true) },
                modifier = Modifier.weight(1f)
            )
            ThemeModeOptionPill3D(
                label = "الوضع النهاري",
                icon = AlKamelIcons.LightMode,
                selected = !isDark,
                variant = Button3DVariant.ORANGE_RED,
                tag = "${tag}_light",
                onClick = { if (isDark) controller.onToggle(false) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ThemeModeOptionPill3D(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    variant: Button3DVariant,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selected) {
        GradientButton3D(
            text = label,
            icon = icon,
            variant = variant,
            cornerRadius = 14.dp,
            minHeight = 42.dp,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            tag = tag,
            onClick = onClick,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(14.dp))
                .testTag(tag)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = AlKamelTheme.colors.textMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = AlKamelTheme.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
