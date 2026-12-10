package com.alkamel.sales.ui.graphics3d

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.alkamel.sales.ui.theme.AlkamelColors
import kotlin.math.abs

/**
 * Interactive 3D Bento Card with Tri-Color gradient border, layered ambient glow,
 * and non-blocking passive pointer tilt (never consumes clicks or LazyColumn scroll).
 */
@Composable
fun Interactive3DBentoCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    maxTiltDegrees: Float = 10f,
    darkTheme: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var rawTiltX by remember { mutableFloatStateOf(0f) }
    var rawTiltY by remember { mutableFloatStateOf(0f) }

    val tiltX by animateFloatAsState(
        targetValue = rawTiltX,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "tiltX"
    )
    val tiltY by animateFloatAsState(
        targetValue = rawTiltY,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "tiltY"
    )

    val shape = RoundedCornerShape(cornerRadius)
    val surfaceBrush = if (darkTheme) {
        Brush.linearGradient(
            colors = listOf(
                AlkamelColors.DarkSurfaceElevated,
                AlkamelColors.DarkSurface,
                AlkamelColors.DarkBackground
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                AlkamelColors.LightSurface,
                AlkamelColors.LightSurfaceElevated
            )
        )
    }
    val contentColor = if (darkTheme) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { cardSize = it }
            .graphicsLayer {
                rotationX = tiltX
                rotationY = tiltY
                cameraDistance = 12f * density
                val activeTilt = abs(tiltX) + abs(tiltY)
                val scale = 1f + (activeTilt / 250f).coerceAtMost(0.03f)
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (darkTheme) 16.dp else 10.dp,
                shape = shape,
                ambientColor = AlkamelColors.BrandOrange.copy(alpha = if (darkTheme) 0.35f else 0.16f),
                spotColor = AlkamelColors.BrandBlue.copy(alpha = if (darkTheme) 0.45f else 0.20f)
            )
            .clip(shape)
            .background(brush = surfaceBrush)
            .border(
                width = 1.5.dp,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        AlkamelColors.BrandRed,
                        AlkamelColors.BrandOrangeBright,
                        AlkamelColors.BrandBlueBright
                    )
                ),
                shape = shape
            )
            // Passive Initial-pass observer with movement threshold: never consumes taps or scroll gestures
            .pointerInput(maxTiltDegrees) {
                awaitPointerEventScope {
                    var startX = 0f
                    var startY = 0f
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active != null && cardSize.width > 0 && cardSize.height > 0) {
                            if (!dragging) {
                                startX = active.position.x
                                startY = active.position.y
                                dragging = true
                            } else {
                                val dx = active.position.x - startX
                                val dy = active.position.y - startY
                                if (abs(dx) > 10f || abs(dy) > 10f) {
                                    val normX = (active.position.x / cardSize.width.toFloat()).coerceIn(0f, 1f) - 0.5f
                                    val normY = (active.position.y / cardSize.height.toFloat()).coerceIn(0f, 1f) - 0.5f
                                    rawTiltY = (normX * maxTiltDegrees * 2f).coerceIn(-maxTiltDegrees, maxTiltDegrees)
                                    rawTiltX = (-normY * maxTiltDegrees * 2f).coerceIn(-maxTiltDegrees, maxTiltDegrees)
                                }
                            }
                        } else {
                            dragging = false
                            rawTiltX = 0f
                            rawTiltY = 0f
                        }
                    }
                }
            }
            .padding(16.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}
