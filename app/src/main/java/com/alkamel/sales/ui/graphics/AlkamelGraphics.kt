package com.alkamel.sales.ui.graphics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object AlkamelGraphicsPalette {
    val Red = Color(0xFFE11D48)
    val RedDark = Color(0xFF9F1239)
    val Blue = Color(0xFF1D4ED8)
    val BlueBright = Color(0xFF2563EB)
    val Orange = Color(0xFFEA580C)
    val OrangeBright = Color(0xFFF97316)
}

@Composable
fun TriColorAmbientGlow(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    AlkamelGraphicsPalette.OrangeBright.copy(alpha = 0.24f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.85f, size.height * 0.15f),
                radius = size.maxDimension * 0.65f
            ),
            radius = size.maxDimension * 0.65f,
            center = Offset(size.width * 0.85f, size.height * 0.15f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    AlkamelGraphicsPalette.BlueBright.copy(alpha = 0.24f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.15f, size.height * 0.85f),
                radius = size.maxDimension * 0.65f
            ),
            radius = size.maxDimension * 0.65f,
            center = Offset(size.width * 0.15f, size.height * 0.85f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    AlkamelGraphicsPalette.Red.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.5f, size.height * 0.2f),
                radius = size.maxDimension * 0.5f
            ),
            radius = size.maxDimension * 0.5f,
            center = Offset(size.width * 0.5f, size.height * 0.2f)
        )
    }
}

@Composable
fun TriColorGradientBorder(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    strokeWidth: Dp = 1.5.dp
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val strokePx = strokeWidth.toPx()
        val radiusPx = cornerRadius.toPx()
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    AlkamelGraphicsPalette.Red,
                    AlkamelGraphicsPalette.OrangeBright,
                    AlkamelGraphicsPalette.BlueBright
                ),
                start = Offset(size.width, 0f),
                end = Offset(0f, size.height)
            ),
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(size.width - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = strokePx)
        )
    }
}

@Composable
fun RadialMetricRing(
    progress: Float,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 56.dp,
    strokeWidth: Dp = 6.dp,
    accentColor: Color = AlkamelGraphicsPalette.OrangeBright,
    trackColor: Color = Color.White.copy(alpha = 0.10f),
    centerContent: @Composable () -> Unit = {}
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier.size(sizeDp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        accentColor,
                        AlkamelGraphicsPalette.BlueBright,
                        accentColor
                    )
                ),
                startAngle = -90f,
                sweepAngle = 360f * clampedProgress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        centerContent()
    }
}

@Composable
fun SalesSmoothAreaChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = AlkamelGraphicsPalette.OrangeBright,
    secondaryColor: Color = AlkamelGraphicsPalette.BlueBright
) {
    if (values.size < 2) return

    Canvas(modifier = modifier) {
        val maxVal = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val minVal = (values.minOrNull() ?: 0f).coerceAtMost(maxVal)
        val range = (maxVal - minVal).takeIf { it > 0f } ?: 1f

        val topPad = size.height * 0.16f
        val bottomPad = size.height * 0.14f
        val usableHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val stepX = size.width / (values.size - 1).toFloat()

        val points = values.mapIndexed { index, v ->
            val x = index * stepX
            val normalized = (v - minVal) / range
            val y = topPad + (1f - normalized) * usableHeight
            Offset(x, y)
        }

        val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.size - 1) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val controlX1 = p0.x + (p1.x - p0.x) * 0.45f
                val controlX2 = p0.x + (p1.x - p0.x) * 0.55f
                cubicTo(controlX1, p0.y, controlX2, p1.y, p1.x, p1.y)
            }
        }

        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(points.last().x, size.height)
            lineTo(points.first().x, size.height)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    lineColor.copy(alpha = 0.32f),
                    secondaryColor.copy(alpha = 0.06f),
                    Color.Transparent
                )
            )
        )

        drawPath(
            path = linePath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    AlkamelGraphicsPalette.Red,
                    lineColor,
                    secondaryColor
                )
            ),
            style = Stroke(
                width = 3.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        points.forEachIndexed { idx, pt ->
            val isLast = idx == points.lastIndex
            drawCircle(
                color = if (isLast) lineColor else Color.White,
                radius = if (isLast) 5.dp.toPx() else 3.dp.toPx(),
                center = pt
            )
        }
    }
}
