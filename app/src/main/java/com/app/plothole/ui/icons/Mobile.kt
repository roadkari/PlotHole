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
val PlotHoleIcons.Mobile: ImageVector
    get() {
        if (_mobile_2 != null) {
            return _mobile_2!!
        }
        _mobile_2 =
            ImageVector.Builder(
                name = "mobile_2",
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
                        moveTo(7f, 23f)
                        quadTo(6.18f, 23f, 5.59f, 22.41f)
                        reflectiveQuadTo(5f, 21f)
                        verticalLineTo(3f)
                        quadTo(5f, 2.17f, 5.59f, 1.59f)
                        reflectiveQuadTo(7f, 1f)
                        horizontalLineTo(17f)
                        quadToRelative(0.82f, 0f, 1.41f, 0.59f)
                        reflectiveQuadTo(19f, 3f)
                        verticalLineTo(6.1f)
                        quadToRelative(0.45f, 0.18f, 0.73f, 0.55f)
                        reflectiveQuadTo(20f, 7.5f)
                        verticalLineToRelative(2f)
                        quadToRelative(0f, 0.47f, -0.27f, 0.85f)
                        reflectiveQuadTo(19f, 10.9f)
                        verticalLineTo(21f)
                        quadToRelative(0f, 0.82f, -0.59f, 1.41f)
                        reflectiveQuadTo(17f, 23f)
                        horizontalLineTo(7f)
                        close()
                        moveTo(7f, 21f)
                        horizontalLineTo(17f)
                        verticalLineTo(3f)
                        horizontalLineTo(7f)
                        verticalLineTo(21f)
                        close()
                        moveToRelative(0f, 0f)
                        verticalLineTo(3f)
                        verticalLineTo(21f)
                        close()
                        moveToRelative(5.71f, -1.29f)
                        quadTo(13f, 19.43f, 13f, 19f)
                        reflectiveQuadTo(12.71f, 18.29f)
                        reflectiveQuadTo(12f, 18f)
                        reflectiveQuadToRelative(-0.71f, 0.29f)
                        reflectiveQuadTo(11f, 19f)
                        reflectiveQuadToRelative(0.29f, 0.71f)
                        reflectiveQuadTo(12f, 20f)
                        reflectiveQuadToRelative(0.71f, -0.29f)
                        close()
                    }
                }
                .build()
        return _mobile_2!!
    }

private var _mobile_2: ImageVector? = null
