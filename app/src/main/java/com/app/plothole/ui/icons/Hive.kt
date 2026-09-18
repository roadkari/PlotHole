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
val PlotHoleIcons.Hive: ImageVector
    get() {
        if (_hive != null) {
            return _hive!!
        }
        _hive =
            ImageVector.Builder(
                name = "hive",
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
                        moveTo(9.75f, 22f)
                        lineTo(8.05f, 19f)
                        horizontalLineTo(4.75f)
                        lineTo(2.5f, 15f)
                        lineTo(4.2f, 12f)
                        lineTo(2.5f, 9f)
                        lineTo(4.75f, 5f)
                        horizontalLineToRelative(3.3f)
                        lineTo(9.75f, 2f)
                        horizontalLineToRelative(4.5f)
                        lineToRelative(1.7f, 3f)
                        horizontalLineToRelative(3.3f)
                        lineTo(21.5f, 9f)
                        lineToRelative(-1.7f, 3f)
                        lineToRelative(1.7f, 3f)
                        lineToRelative(-2.25f, 4f)
                        horizontalLineToRelative(-3.3f)
                        lineToRelative(-1.7f, 3f)
                        horizontalLineTo(9.75f)
                        close()
                        moveToRelative(6.2f, -11f)
                        horizontalLineTo(18.1f)
                        lineTo(19.2f, 9f)
                        lineTo(18.1f, 7f)
                        horizontalLineTo(15.95f)
                        lineTo(14.83f, 9f)
                        lineToRelative(1.13f, 2f)
                        close()
                        moveToRelative(-5f, 3f)
                        horizontalLineToRelative(2.1f)
                        lineToRelative(1.13f, -2f)
                        lineTo(13.05f, 10f)
                        horizontalLineToRelative(-2.1f)
                        lineTo(9.83f, 12f)
                        lineToRelative(1.13f, 2f)
                        close()
                        moveToRelative(0f, -6f)
                        horizontalLineToRelative(2.1f)
                        lineTo(14.2f, 5.97f)
                        lineTo(13.08f, 4f)
                        horizontalLineTo(10.93f)
                        lineTo(9.8f, 5.97f)
                        lineTo(10.95f, 8f)
                        close()
                        moveTo(5.93f, 11f)
                        horizontalLineTo(8.05f)
                        lineTo(9.18f, 9f)
                        lineTo(8.05f, 7f)
                        horizontalLineTo(5.93f)
                        lineTo(4.8f, 9f)
                        lineToRelative(1.13f, 2f)
                        close()
                        moveToRelative(0f, 6f)
                        horizontalLineTo(8.05f)
                        lineTo(9.18f, 15f)
                        lineTo(8.05f, 13f)
                        horizontalLineTo(5.9f)
                        lineTo(4.8f, 15f)
                        lineToRelative(1.13f, 2f)
                        close()
                        moveToRelative(5f, 3f)
                        horizontalLineToRelative(2.15f)
                        lineTo(14.2f, 18.02f)
                        lineTo(13.05f, 16f)
                        horizontalLineToRelative(-2.1f)
                        lineTo(9.8f, 18.02f)
                        lineTo(10.93f, 20f)
                        close()
                        moveToRelative(5.03f, -3f)
                        horizontalLineToRelative(2.12f)
                        lineTo(19.2f, 15f)
                        lineTo(18.08f, 13f)
                        horizontalLineTo(15.95f)
                        lineToRelative(-1.13f, 2f)
                        lineToRelative(1.13f, 2f)
                        close()
                    }
                }
                .build()
        return _hive!!
    }

private var _hive: ImageVector? = null
