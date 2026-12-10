package ye.alkamel.cardsender.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat
import ye.alkamel.cardsender.ui.theme.LocalThemeModeController
import ye.alkamel.cardsender.ui.theme.pressScale
import kotlin.math.abs

/**
 * Interactive 3D perspective tilt + dynamic radial glare modifier matching `.tilt-3d`.
 * Observes pointer movement on the Initial pass without consuming events so LazyColumn scrolling
 * and clickable children always continue to work effortlessly.
 */
fun Modifier.tilt3D(
    maxAngleDeg: Float = 10f,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled) return@composed this

    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var targetRotX by remember { mutableFloatStateOf(0f) }
    var targetRotY by remember { mutableFloatStateOf(0f) }
    var targetScale by remember { mutableFloatStateOf(1f) }
    var glareXFraction by remember { mutableFloatStateOf(0.5f) }
    var glareYFraction by remember { mutableFloatStateOf(0.5f) }
    var targetGlareAlpha by remember { mutableFloatStateOf(0f) }

    val rotX by animateFloatAsState(
        targetValue = targetRotX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "tiltRotX"
    )
    val rotY by animateFloatAsState(
        targetValue = targetRotY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "tiltRotY"
    )
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.75f),
        label = "tiltScale"
    )
    val glareAlpha by animateFloatAsState(
        targetValue = targetGlareAlpha,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "tiltGlare"
    )

    this
        .onSizeChanged { cardSize = it }
        .pointerInput(maxAngleDeg) {
            awaitPointerEventScope {
                var downX = 0f
                var downY = 0f
                var tracking = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val active = event.changes.firstOrNull { it.pressed }
                    if (active != null && cardSize.width > 0 && cardSize.height > 0) {
                        if (!tracking) {
                            downX = active.position.x
                            downY = active.position.y
                            tracking = true
                        } else if (abs(active.position.x - downX) > 10f || abs(active.position.y - downY) > 10f) {
                            val px = (active.position.x / cardSize.width.toFloat()).coerceIn(0f, 1f)
                            val py = (active.position.y / cardSize.height.toFloat()).coerceIn(0f, 1f)
                            val normX = px - 0.5f
                            val normY = py - 0.5f
                            targetRotY = (normX * maxAngleDeg * 2f).coerceIn(-maxAngleDeg, maxAngleDeg)
                            targetRotX = (-normY * maxAngleDeg * 2f).coerceIn(-maxAngleDeg, maxAngleDeg)
                            targetScale = 1.015f
                            glareXFraction = px
                            glareYFraction = py
                            targetGlareAlpha = 1f
                        }
                    } else {
                        tracking = false
                        targetRotX = 0f
                        targetRotY = 0f
                        targetScale = 1f
                        targetGlareAlpha = 0f
                    }
                }
            }
        }
        .graphicsLayer {
            rotationX = rotX
            rotationY = rotY
            scaleX = scale
            scaleY = scale
            cameraDistance = 12f * density
        }
        .drawWithContent {
            drawContent()
            if (glareAlpha > 0.01f) {
                val cx = size.width * glareXFraction
                val cy = size.height * glareYFraction
                val radius = size.maxDimension * 0.78f
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to Color.White.copy(alpha = 0.26f * glareAlpha),
                            0.36f to Color.White.copy(alpha = 0.07f * glareAlpha),
                            0.72f to Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = radius.coerceAtLeast(1f)
                    )
                )
            }
        }
}

/**
 * Core `.surface-3d` beveled Bento card with 165° elevated-to-base gradient, top specular highlight,
 * bottom inner shade, multi-layered drop shadow, optional 4dp RTL start accent strip, and optional 3D tilt.
 */
@Composable
fun Surface3D(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    accentBorderColor: Color? = null,
    accentRightBarColor: Color? = null,
    enableTilt: Boolean = false,
    maxTiltAngle: Float = 10f,
    elevation: Dp = 10.dp,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    onClick: (() -> Unit)? = null,
    tag: String = "",
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = AlKamelTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val surfaceBg = MaterialTheme.colorScheme.surface
    val surfaceBrush = remember(ext.isDark, surfaceBg, ext.surfaceElevated, accentBorderColor) {
        if (accentBorderColor != null && !ext.isDark) {
            Brush.linearGradient(
                colors = listOf(
                    accentBorderColor.copy(alpha = 0.06f).compositeOver(surfaceBg),
                    surfaceBg
                ),
                start = Offset(0f, 0f),
                end = Offset(120f, 520f)
            )
        } else {
            Brush.linearGradient(
                colors = listOf(ext.surfaceElevated, surfaceBg),
                start = Offset(0f, 0f),
                end = Offset(120f, 520f)
            )
        }
    }
    val borderColor = accentBorderColor?.copy(alpha = if (ext.isDark) 0.48f else 0.65f) ?: ext.cardBorder
    val borderWidth = if (accentBorderColor != null && !ext.isDark) 1.5.dp else 1.dp
    val bevelTop = ext.bevelTop
    val bottomShade = if (ext.isDark) Color.Black.copy(alpha = 0.24f) else Color(0xFF0F172A).copy(alpha = 0.08f)
    val shadowColor = ext.bevelBottom

    val contentColor = MaterialTheme.colorScheme.onSurface
    val allowTilt = enableTilt && onClick == null

    Box(
        modifier = modifier
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
            .tilt3D(maxAngleDeg = maxTiltAngle, enabled = allowTilt)
            .shadow(
                elevation = if (ext.isDark) elevation else (elevation * 0.7f),
                shape = shape,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
            .clip(shape)
            .background(surfaceBrush)
            .border(borderWidth, borderColor, shape)
            .drawWithContent {
                drawContent()
                // Top inner specular highlight (inset 0 1px 0 var(--bevel-top))
                drawLine(
                    color = bevelTop,
                    start = Offset(cornerRadius.toPx() * 0.45f, 1.dp.toPx()),
                    end = Offset(size.width - cornerRadius.toPx() * 0.45f, 1.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx()
                )
                // Bottom inner subtle bevel shade
                drawLine(
                    color = bottomShade,
                    start = Offset(cornerRadius.toPx() * 0.45f, size.height - 1.dp.toPx()),
                    end = Offset(size.width - cornerRadius.toPx() * 0.45f, size.height - 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
                // Optional 4dp RTL start (right) accent bar matching `border-right: 4px solid ...`
                if (accentRightBarColor != null) {
                    val barW = 4.dp.toPx()
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - barW else 0f
                    drawRect(
                        color = accentRightBarColor,
                        topLeft = Offset(x, 0f),
                        size = Size(barW, size.height)
                    )
                }
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(),
                        onClick = onClick
                    )
                } else Modifier
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * Recessed 3D inset container matching `.recessed-3d` (used inside Hero card, modal inputs, progress tracks, and theme switch).
 */
@Composable
fun Recessed3D(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    darkOverride: Boolean? = null,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    onClick: (() -> Unit)? = null,
    tag: String = "",
    content: @Composable BoxScope.() -> Unit
) {
    val ext = AlKamelTheme.colors
    val useDark = darkOverride ?: ext.isDark
    val bg = if (useDark) AlkamelColors.DarkRecessed else AlkamelColors.LightRecessed
    val border = if (useDark) Color.White.copy(alpha = 0.09f) else Color(0xFF0F172A).copy(alpha = 0.16f)
    val innerShadow = if (useDark) Color.Black.copy(alpha = 0.50f) else Color(0xFF0F172A).copy(alpha = 0.10f)
    val shape = RoundedCornerShape(cornerRadius)

    val contentColor = if (useDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    Box(
        modifier = modifier
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .drawBehind {
                // Top inner inset shadow
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(innerShadow, Color.Transparent),
                        startY = 0f,
                        endY = 8.dp.toPx()
                    )
                )
            }
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding)
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/**
 * Interactive 3D Hero Card matching `.hero-card-3d`:
 * 26.dp corners, 135° Crimson -> Orange -> Royal Blue gradient, top-right white radial highlight,
 * crimson+blue ambient drop glow, beveled white top edge, and interactive 12° 3D tilt.
 */
@Composable
fun HeroCard3D(
    modifier: Modifier = Modifier,
    brush: Brush = AlkamelColors.ExecutiveHeroGradient,
    cornerRadius: Dp = 26.dp,
    enableTilt: Boolean = true,
    maxTiltAngle: Float = 12f,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .tilt3D(maxAngleDeg = maxTiltAngle, enabled = enableTilt)
            .shadow(
                elevation = 18.dp,
                shape = shape,
                ambientColor = AlkamelColors.BrandRed.copy(alpha = 0.50f),
                spotColor = AlkamelColors.BrandBlue.copy(alpha = 0.52f)
            )
            .clip(shape)
            .background(brush)
            .border(1.dp, Color.White.copy(alpha = 0.26f), shape)
            .drawWithContent {
                // Radial top-right highlight (85% 15%, white 0.18 -> transparent)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.15f),
                        radius = size.maxDimension * 0.48f
                    ),
                    radius = size.maxDimension * 0.48f,
                    center = Offset(size.width * 0.85f, size.height * 0.15f)
                )
                drawContent()
                // Crisp top inner specular bevel
                drawLine(
                    color = Color.White.copy(alpha = 0.45f),
                    start = Offset(cornerRadius.toPx() * 0.5f, 1.dp.toPx()),
                    end = Offset(size.width - cornerRadius.toPx() * 0.5f, 1.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
                // Bottom inner dark bevel
                drawLine(
                    color = Color.Black.copy(alpha = 0.30f),
                    start = Offset(cornerRadius.toPx() * 0.5f, size.height - 1.5.dp.toPx()),
                    end = Offset(size.width - cornerRadius.toPx() * 0.5f, size.height - 1.5.dp.toPx()),
                    strokeWidth = 2.5.dp.toPx()
                )
            }
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    }
}

enum class Button3DVariant { ORANGE_RED, ROYAL_BLUE }

/**
 * 3D Tactile Gradient Button matching `.btn-3d-orange-red` and `.btn-3d-royal-blue`.
 */
@Composable
fun GradientButton3D(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: Button3DVariant = Button3DVariant.ORANGE_RED,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    cornerRadius: Dp = 16.dp,
    minHeight: Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    tag: String = ""
) {
    val ext = AlKamelTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(cornerRadius)
    val disabledBg = ext.recessedSurface
    val gradient = when {
        !enabled -> Brush.horizontalGradient(listOf(disabledBg, disabledBg))
        variant == Button3DVariant.ROYAL_BLUE -> AlkamelColors.RoyalBlue3DGradient
        else -> AlkamelColors.OrangeRed3DGradient
    }
    val glowColor = when {
        !enabled -> Color.Transparent
        variant == Button3DVariant.ROYAL_BLUE -> AlkamelColors.BrandBlue.copy(alpha = 0.55f)
        else -> AlkamelColors.BrandRed.copy(alpha = 0.50f)
    }
    val contentColor = if (enabled) Color.White else ext.textMuted

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .then(if (tag.isNotBlank()) Modifier.testTag(tag) else Modifier)
            .pressScale(interactionSource, pressedScale = 0.96f)
            .shadow(
                elevation = if (enabled) 9.dp else 0.dp,
                shape = shape,
                ambientColor = glowColor,
                spotColor = glowColor
            )
            .clip(shape)
            .background(gradient)
            .border(1.dp, if (enabled) Color.White.copy(alpha = 0.24f) else ext.cardBorderStrong, shape)
            .drawWithContent {
                drawContent()
                if (enabled) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.38f),
                        start = Offset(cornerRadius.toPx() * 0.45f, 1.dp.toPx()),
                        end = Offset(size.width - cornerRadius.toPx() * 0.45f, 1.dp.toPx()),
                        strokeWidth = 1.4.dp.toPx()
                    )
                    drawLine(
                        color = Color.Black.copy(alpha = 0.28f),
                        start = Offset(cornerRadius.toPx() * 0.45f, size.height - 1.dp.toPx()),
                        end = Offset(size.width - cornerRadius.toPx() * 0.45f, size.height - 1.dp.toPx()),
                        strokeWidth = 2.dp.toPx()
                    )
                }
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Shared Branded Top Header matching the interactive 3D reference:
 * - Start (RTL right): Tri-Color ringed circular shopping cart button (opens navigation drawer) + «الكامل مبيعات» + live subtitle
 * - End (RTL left): Compact 3D Orange-Red «⚡ إرسال سريع» button + Dark/Light toggle box + 3D Notification Bell with Crimson Red badge
 */
@Composable
fun AlKamelBrandedHeader(
    title: String = "الكامل اونلاين برو",
    subtitle: String,
    badgeCount: Int = 0,
    drawerTag: String = "dashboard_drawer_button",
    themeToggleTag: String = "dashboard_theme_toggle_button",
    notificationsTag: String = "dashboard_notifications_button",
    quickSendTag: String = "header_quick_send_button",
    onOpenDrawer: () -> Unit,
    onQuickSend: () -> Unit,
    onOpenNotifications: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val themeController = LocalThemeModeController.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // RTL Right: Circular Tri-Color Ring App Icon (Drawer trigger) + Title & Subtitle
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .testTag(drawerTag)
                    .clickable(onClick = onOpenDrawer)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .shadow(8.dp, CircleShape, ambientColor = ext.bevelBottom, spotColor = ext.bevelBottom)
                        .clip(CircleShape)
                        .background(AlkamelColors.TriColorGradient)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(ext.surfaceElevated, MaterialTheme.colorScheme.surface)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Sales,
                            contentDescription = "القائمة الجانبية",
                            tint = ext.brandOrange,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // RTL Left: Quick Send 3D CTA + Theme Toggle + Notification Bell Box
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GradientButton3D(
                    text = "إرسال سريع",
                    icon = AlKamelIcons.Bolt,
                    variant = Button3DVariant.ORANGE_RED,
                    cornerRadius = 14.dp,
                    minHeight = 40.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                    tag = quickSendTag,
                    onClick = onQuickSend
                )

                val actionBtnBorder = if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
                // Direct Dark / Light 3D Icon Toggle
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .testTag(themeToggleTag)
                        .shadow(6.dp, RoundedCornerShape(14.dp), ambientColor = ext.bevelBottom, spotColor = ext.bevelBottom)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(ext.surfaceElevated, MaterialTheme.colorScheme.surface)))
                        .border(1.dp, actionBtnBorder, RoundedCornerShape(14.dp))
                        .clickable { themeController.onToggle(!themeController.isDark) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (themeController.isDark) AlKamelIcons.LightMode else AlKamelIcons.DarkMode,
                        contentDescription = if (themeController.isDark) "الوضع النهاري" else "الوضع الداكن",
                        tint = if (themeController.isDark) AlkamelColors.BrandOrangeBright else ext.brandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // 3D Notification Bell with Crimson Red Badge
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .testTag(notificationsTag)
                        .clickable(onClick = onOpenNotifications),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .shadow(6.dp, RoundedCornerShape(14.dp), ambientColor = ext.bevelBottom, spotColor = ext.bevelBottom)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(ext.surfaceElevated, MaterialTheme.colorScheme.surface)))
                            .border(1.dp, actionBtnBorder, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Notifications,
                            contentDescription = "التنبيهات",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (badgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = (-3).dp, y = (-3).dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(ext.brandRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.75f), thickness = 1.dp)
    }
}

/**
 * Native Canvas Radial Metric Ring matching the SVG stock progress ring in Inventory Screen.
 */
@Composable
fun RadialStockRing(
    progress: Float,
    percentageText: String,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 60.dp
) {
    val ext = AlKamelTheme.colors
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier.size(sizeDp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 5.5.dp.toPx()
            val inset = strokeW / 2f + 2.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)

            // Track circle
            drawArc(
                color = if (ext.isDark) Color(0xFF94A3B8).copy(alpha = 0.24f) else Color(0xFF64748B).copy(alpha = 0.30f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            // Tri-Color progress arc
            if (clamped > 0.01f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to ext.brandRed,
                        0.5f to ext.brandOrange,
                        1.0f to ext.brandBlue
                    ),
                    startAngle = -90f,
                    sweepAngle = 360f * clamped,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }
        }
        Text(
            text = ArabicTextFormat.ltr(percentageText),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Interactive Cubic Bezier Sales Chart matching the HTML SVG chart:
 * Smooth Tri-Color gradient curve (#E11D48 -> #F97316 -> #2563EB), vertical orange-to-blue gradient fill,
 * and interactive tappable data points that update the readout live.
 */
@Composable
fun CurvedSalesBezierChart(
    points: List<DailySalesPoint>,
    modifier: Modifier = Modifier,
    heightDp: Dp = 112.dp,
    onPointSelected: ((DailySalesPoint) -> Unit)? = null
) {
    val ext = AlKamelTheme.colors
    val safePoints = remember(points) {
        if (points.isEmpty()) listOf(DailySalesPoint("", "اليوم", 0, 0)) else points
    }
    var selectedIdx by remember(safePoints) { mutableIntStateOf(safePoints.lastIndex.coerceAtLeast(0)) }
    val maxVal = remember(safePoints) {
        (safePoints.maxOfOrNull { it.totalValue } ?: 0).coerceAtLeast(1)
    }
    val hasAnySales = remember(safePoints) { safePoints.any { it.totalValue > 0 } }
    val nodeColors = remember(safePoints.size, ext.isDark) {
        List(safePoints.size) { idx ->
            val frac = if (safePoints.size <= 1) 1f else idx.toFloat() / (safePoints.size - 1)
            when {
                frac < 0.28f -> ext.brandRed
                frac < 0.65f -> ext.brandOrange
                else -> ext.brandBlue
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp)
                .pointerInput(safePoints) {
                    detectTapGestures { tapOffset ->
                        if (safePoints.isEmpty()) return@detectTapGestures
                        val leftPad = 12.dp.toPx()
                        val rightPad = 12.dp.toPx()
                        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                        val stepX = if (safePoints.size > 1) chartW / (safePoints.size - 1) else 0f
                        var nearest = 0
                        var minDist = Float.MAX_VALUE
                        for (i in safePoints.indices) {
                            val x = if (safePoints.size > 1) leftPad + stepX * i else leftPad + chartW / 2f
                            val d = abs(tapOffset.x - x)
                            if (d < minDist) {
                                minDist = d
                                nearest = i
                            }
                        }
                        selectedIdx = nearest
                        onPointSelected?.invoke(safePoints[nearest])
                    }
                }
        ) {
            val leftPad = 12.dp.toPx()
            val rightPad = 12.dp.toPx()
            val topPad = 14.dp.toPx()
            val bottomPad = 12.dp.toPx()
            val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val baseY = topPad + chartH

            val stepX = if (safePoints.size > 1) chartW / (safePoints.size - 1) else 0f
            val coords = safePoints.mapIndexed { idx, pt ->
                val x = if (safePoints.size > 1) leftPad + stepX * idx else leftPad + chartW / 2f
                val normalized = if (hasAnySales) {
                    (pt.totalValue.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                } else {
                    0.10f
                }
                val y = topPad + chartH * (1f - normalized * 0.88f)
                Offset(x, y)
            }

            if (coords.size >= 2) {
                val curvePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 0 until coords.lastIndex) {
                        val p0 = coords[i]
                        val p1 = coords[i + 1]
                        val midX = (p0.x + p1.x) / 2f
                        cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                    }
                }
                val areaPath = Path().apply {
                    addPath(curvePath)
                    lineTo(coords.last().x, baseY)
                    lineTo(coords.first().x, baseY)
                    close()
                }
                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            AlkamelColors.BrandOrangeBright.copy(alpha = if (hasAnySales) 0.34f else 0.14f),
                            AlkamelColors.BrandBlueBright.copy(alpha = 0.0f)
                        ),
                        startY = topPad,
                        endY = baseY
                    )
                )
                drawPath(
                    path = curvePath,
                    brush = Brush.horizontalGradient(
                        listOf(
                            AlkamelColors.BrandRed,
                            AlkamelColors.BrandOrangeBright,
                            AlkamelColors.BrandBlueBright
                        )
                    ),
                    style = Stroke(
                        width = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            coords.forEachIndexed { idx, pt ->
                val isSelected = idx == selectedIdx
                val nodeColor = nodeColors.getOrElse(idx) { AlkamelColors.BrandBlueBright }
                val outerR = if (isSelected) 6.5.dp.toPx() else 4.5.dp.toPx()
                if (isSelected) {
                    drawCircle(
                        color = nodeColor.copy(alpha = 0.28f),
                        radius = 10.dp.toPx(),
                        center = pt
                    )
                }
                drawCircle(
                    color = Color.White,
                    radius = outerR + 1.6.dp.toPx(),
                    center = pt
                )
                drawCircle(
                    color = nodeColor,
                    radius = outerR,
                    center = pt
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            safePoints.forEachIndexed { idx, pt ->
                val isSelected = idx == selectedIdx
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            selectedIdx = idx
                            onPointSelected?.invoke(pt)
                        }
                        .padding(horizontal = 3.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = pt.dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Medium,
                        color = if (isSelected) ext.brandOrange else ext.textMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
