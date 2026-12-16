package com.app.plothole.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.app.plothole.ui.theme.AxisXColor
import com.app.plothole.ui.theme.AxisYColor
import com.app.plothole.ui.theme.AxisZColor
import com.app.plothole.ui.theme.TelemetryTextStyles
import com.app.plothole.ui.theme.VisualizerGridLine
import com.app.plothole.ui.theme.VisualizerResultantDot
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private class AxisPeakTracker {
    var posPeak by mutableFloatStateOf(0f)
    var negPeak by mutableFloatStateOf(0f)
    private var posHoldSec = 0f
    private var negHoldSec = 0f

    fun update(normValue: Float, dtSec: Float) {
        if (normValue > posPeak) {
            posPeak = normValue
            posHoldSec = 0.35f
        } else if (posHoldSec > 0f) {
            posHoldSec -= dtSec
        } else {
            posPeak = (posPeak - dtSec * 1.4f).coerceAtLeast(0f)
        }

        val negMag = -normValue
        if (negMag > negPeak) {
            negPeak = negMag
            negHoldSec = 0.35f
        } else if (negHoldSec > 0f) {
            negHoldSec -= dtSec
        } else {
            negPeak = (negPeak - dtSec * 1.4f).coerceAtLeast(0f)
        }
    }
}

private class AxisAnimState {
    var smoothX by mutableFloatStateOf(0f)
    var smoothY by mutableFloatStateOf(0f)
    var smoothZ by mutableFloatStateOf(0f)
    val peakX = AxisPeakTracker()
    val peakY = AxisPeakTracker()
    val peakZ = AxisPeakTracker()
}

private fun normalizeAccel(value: Float): Float {
    if (!value.isFinite()) return 0f
    // Soft saturation: sensitive to small bumps while cleanly clamping severe hits
    return ((value / (abs(value) + 3.5f)) * 1.15f).coerceIn(-1f, 1f)
}

@Composable
fun TelemetryAxisVisualizer(
    accelX: Float,
    accelY: Float,
    accelZ: Float,
    modifier: Modifier = Modifier
) {
    val latestX by rememberUpdatedState(accelX)
    val latestY by rememberUpdatedState(accelY)
    val latestZ by rememberUpdatedState(accelZ)

    val animState = remember { AxisAnimState() }
    val textMeasurer = rememberTextMeasurer()

    val bgColor = MaterialTheme.colorScheme.background
    val labelStyleX = remember { TelemetryTextStyles.canvasAxisLabel.copy(color = AxisXColor) }
    val labelStyleY = remember { TelemetryTextStyles.canvasAxisLabel.copy(color = AxisYColor) }
    val labelStyleZ = remember { TelemetryTextStyles.canvasAxisLabel.copy(color = AxisZColor) }

    LaunchedEffect(Unit) {
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val dtSec = if (lastFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                lastFrameNanos = frameNanos

                val targetX = normalizeAccel(latestX)
                val targetY = normalizeAccel(latestY)
                val targetZ = normalizeAccel(latestZ)

                // ~45 ms exponential smoothing for fluid 60+ FPS motion
                val alpha = 1f - exp(-dtSec / 0.045f)
                animState.smoothX += (targetX - animState.smoothX) * alpha
                animState.smoothY += (targetY - animState.smoothY) * alpha
                animState.smoothZ += (targetZ - animState.smoothZ) * alpha

                // Raw normalized peaks preserve short ~100 ms pothole spikes
                animState.peakX.update(targetX, dtSec)
                animState.peakY.update(targetY, dtSec)
                animState.peakZ.update(targetZ, dtSec)
            }
        }
    }

    val cardShape = RoundedCornerShape(16.dp)
    Box(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        ) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.52f
            val focal = min(size.width, size.height) * 2.1f
            val camDist = 6.5f
            val axisLen = 1.25f

            val yaw = Math.toRadians(36.0)
            val pitch = Math.toRadians(24.0)
            val cosYaw = cos(yaw).toFloat()
            val sinYaw = sin(yaw).toFloat()
            val cosPitch = cos(pitch).toFloat()
            val sinPitch = sin(pitch).toFloat()

            fun project(wx: Float, wy: Float, wz: Float): Offset {
                val x1 = wx * cosYaw - wz * sinYaw
                val z1 = wx * sinYaw + wz * cosYaw
                val y2 = wy * cosPitch - z1 * sinPitch
                val z2 = wy * sinPitch + z1 * cosPitch
                val scale = focal / (camDist - z2)
                return Offset(cx + x1 * scale, cy - y2 * scale)
            }

            // 1. Perspective floor grid (fewer lines + slightly wider stroke prevents horizon moiré)
            val gridHalf = 3.2f
            val gridSteps = 4
            val step = gridHalf / gridSteps
            val gridStroke = 1.15.dp.toPx()

            for (i in -gridSteps..gridSteps) {
                val coord = i * step
                if (i != 0) {
                    drawLine(
                        color = VisualizerGridLine,
                        start = project(coord, 0f, -gridHalf),
                        end = project(coord, 0f, gridHalf),
                        strokeWidth = gridStroke
                    )
                    drawLine(
                        color = VisualizerGridLine,
                        start = project(-gridHalf, 0f, coord),
                        end = project(gridHalf, 0f, coord),
                        strokeWidth = gridStroke
                    )
                }
            }

            // 2. Resting axis guide lines
            val origin = project(0f, 0f, 0f)
            val guideStroke = 1.25.dp.toPx()

            drawLine(
                color = AxisXColor.copy(alpha = 0.30f),
                start = project(-gridHalf, 0f, 0f),
                end = project(gridHalf, 0f, 0f),
                strokeWidth = guideStroke
            )
            drawLine(
                color = AxisZColor.copy(alpha = 0.30f),
                start = project(0f, 0f, -gridHalf),
                end = project(0f, 0f, gridHalf),
                strokeWidth = guideStroke
            )
            drawLine(
                color = AxisYColor.copy(alpha = 0.30f),
                start = project(0f, -axisLen, 0f),
                end = project(0f, axisLen, 0f),
                strokeWidth = guideStroke
            )

            // 3. Elliptical edge-fade vignette: dissolves outer grid smoothly into background
            if (size.width > 0f && size.height > 0f) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val halfW = size.width * 0.5f
                withTransform({
                    scale(scaleX = 1f, scaleY = size.height / size.width, pivot = center)
                }) {
                    drawRect(
                        brush = Brush.radialGradient(
                            0.0f to Color.Transparent,
                            0.52f to Color.Transparent,
                            0.85f to bgColor.copy(alpha = 0.78f),
                            1.0f to bgColor,
                            center = center,
                            radius = halfW,
                            tileMode = TileMode.Clamp
                        ),
                        topLeft = Offset(0f, center.y - halfW),
                        size = Size(size.width, size.width)
                    )
                }
            }

            // 4. Peak-hold ghost markers (drawn above vignette so spikes stay crisp)
            drawPeakMarker(
                origin,
                project(animState.peakX.posPeak * axisLen, 0f, 0f),
                AxisXColor,
                animState.peakX.posPeak
            )
            drawPeakMarker(
                origin,
                project(-animState.peakX.negPeak * axisLen, 0f, 0f),
                AxisXColor,
                animState.peakX.negPeak
            )

            drawPeakMarker(
                origin,
                project(0f, animState.peakY.posPeak * axisLen, 0f),
                AxisYColor,
                animState.peakY.posPeak
            )
            drawPeakMarker(
                origin,
                project(0f, -animState.peakY.negPeak * axisLen, 0f),
                AxisYColor,
                animState.peakY.negPeak
            )

            drawPeakMarker(
                origin,
                project(0f, 0f, animState.peakZ.posPeak * axisLen),
                AxisZColor,
                animState.peakZ.posPeak
            )
            drawPeakMarker(
                origin,
                project(0f, 0f, -animState.peakZ.negPeak * axisLen),
                AxisZColor,
                animState.peakZ.negPeak
            )

            // 5. Live smoothed force arrows
            val sx = animState.smoothX
            val sy = animState.smoothY
            val sz = animState.smoothZ

            drawForceArrow(origin, project(sx * axisLen, 0f, 0f), AxisXColor, abs(sx))
            drawForceArrow(origin, project(0f, 0f, sz * axisLen), AxisZColor, abs(sz))
            drawForceArrow(origin, project(0f, sy * axisLen, 0f), AxisYColor, abs(sy))

            // 6. 3D Resultant G-Dot + vertical drop-line to X-Z floor plane
            val floorShadow = project(sx * axisLen, 0f, sz * axisLen)
            val tip3d = project(sx * axisLen, sy * axisLen, sz * axisLen)

            drawLine(
                color = VisualizerResultantDot.copy(alpha = 0.25f),
                start = floorShadow,
                end = tip3d,
                strokeWidth = 1.dp.toPx()
            )
            drawCircle(
                color = VisualizerResultantDot.copy(alpha = 0.22f),
                radius = 3.dp.toPx(),
                center = floorShadow
            )
            drawCircle(
                color = VisualizerResultantDot.copy(alpha = 0.25f),
                radius = 7.dp.toPx(),
                center = tip3d
            )
            drawCircle(
                color = VisualizerResultantDot,
                radius = 3.2.dp.toPx(),
                center = tip3d
            )
            drawCircle(
                color = VisualizerResultantDot.copy(alpha = 0.65f),
                radius = 2.5.dp.toPx(),
                center = origin
            )

            // 7. Axis labels
            val xLabelPos = project(axisLen + 0.22f, 0f, 0f)
            val yLabelPos = project(0f, axisLen + 0.14f, 0f)
            val zLabelPos = project(0f, 0f, axisLen + 0.22f)

            val xLayout = textMeasurer.measure("X", labelStyleX)
            val yLayout = textMeasurer.measure("Y", labelStyleY)
            val zLayout = textMeasurer.measure("Z", labelStyleZ)

            drawText(
                textLayoutResult = xLayout,
                topLeft = Offset(
                    xLabelPos.x - xLayout.size.width * 0.5f,
                    xLabelPos.y - xLayout.size.height * 0.5f
                )
            )
            drawText(
                textLayoutResult = yLayout,
                topLeft = Offset(
                    yLabelPos.x + 8.dp.toPx(),
                    yLabelPos.y - yLayout.size.height * 0.5f
                )
            )
            drawText(
                textLayoutResult = zLayout,
                topLeft = Offset(
                    zLabelPos.x - zLayout.size.width * 0.5f,
                    zLabelPos.y - zLayout.size.height * 0.5f
                )
            )
        }
    }
}

private fun DrawScope.drawPeakMarker(
    origin: Offset,
    peakTip: Offset,
    color: Color,
    magnitude: Float
) {
    if (magnitude < 0.08f) return
    val dx = peakTip.x - origin.x
    val dy = peakTip.y - origin.y
    val len = hypot(dx, dy)
    if (len < 6f) return

    val fadeAlpha = (magnitude * 1.4f).coerceIn(0.15f, 0.75f)
    // Faint ghost trail
    drawLine(
        color = color.copy(alpha = fadeAlpha * 0.35f),
        start = origin,
        end = peakTip,
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round
    )

    // Crisp perpendicular peak cap tick
    val ux = dx / len
    val uy = dy / len
    val px = -uy * 5.dp.toPx()
    val py = ux * 5.dp.toPx()
    drawLine(
        color = color.copy(alpha = fadeAlpha),
        start = Offset(peakTip.x - px, peakTip.y - py),
        end = Offset(peakTip.x + px, peakTip.y + py),
        strokeWidth = 2.2.dp.toPx(),
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawForceArrow(
    origin: Offset,
    tip: Offset,
    color: Color,
    magnitude: Float
) {
    val dx = tip.x - origin.x
    val dy = tip.y - origin.y
    val len = hypot(dx, dy)
    if (magnitude < 0.025f || len < 4f) return

    val angle = atan2(dy, dx)
    val headLen = (9.dp.toPx()).coerceAtMost(len * 0.65f)
    val headHalfWidth = headLen * 0.52f
    val shaftEnd = Offset(
        tip.x - cos(angle) * (headLen * 0.7f),
        tip.y - sin(angle) * (headLen * 0.7f)
    )

    // Subtle outer glow
    drawLine(
        color = color.copy(alpha = 0.24f),
        start = origin,
        end = shaftEnd,
        strokeWidth = 7.dp.toPx(),
        cap = StrokeCap.Round
    )

    // Sharp core shaft
    drawLine(
        color = color,
        start = origin,
        end = shaftEnd,
        strokeWidth = 3.dp.toPx(),
        cap = StrokeCap.Round
    )

    // Solid arrowhead triangle
    val baseX = tip.x - cos(angle) * headLen
    val baseY = tip.y - sin(angle) * headLen
    val perpX = -sin(angle) * headHalfWidth
    val perpY = cos(angle) * headHalfWidth

    val headPath = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(baseX + perpX, baseY + perpY)
        lineTo(baseX - perpX, baseY - perpY)
        close()
    }
    drawPath(path = headPath, color = color)
}