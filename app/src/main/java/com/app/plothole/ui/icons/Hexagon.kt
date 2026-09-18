package com.app.plothole.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
val PlotHoleIcons.Hexagon: ImageVector
    get() {
        if (_hexagon != null) {
            return _hexagon!!
        }
        _hexagon =
            ImageVector.Builder(
                name = "hexagon",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
                .apply {
                    path(
                        fill = SolidColor(Color.Black),
                        fillAlpha = 1f,
                        stroke = null,
                        strokeAlpha = 1f,
                        strokeLineWidth = 1f,
                        strokeLineCap = StrokeCap.Butt,
                        strokeLineJoin = StrokeJoin.Bevel,
                        strokeLineMiter = 1f,
                        pathFillType = PathFillType.NonZero,
                    ) {
                        moveTo(6.8f, 21f)
                        lineTo(1.6f, 12f)
                        lineTo(6.8f, 3f)
                        horizontalLineTo(17.2f)
                        lineToRelative(5.2f, 9f)
                        lineToRelative(-5.2f, 9f)
                        horizontalLineTo(6.8f)
                        close()
                        moveTo(7.95f, 19f)
                        horizontalLineToRelative(8.1f)
                        lineToRelative(4.03f, -7f)
                        lineTo(16.05f, 5f)
                        horizontalLineTo(7.95f)
                        lineTo(3.9f, 12f)
                        lineToRelative(4.05f, 7f)
                        close()
                        moveTo(12f, 12f)
                        close()
                    }
                }
                .build()
        return _hexagon!!
    }

private var _hexagon: ImageVector? = null
