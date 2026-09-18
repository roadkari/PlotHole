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
val PlotHoleIcons.APKInstall: ImageVector
    get() {
        if (_apk_install != null) {
            return _apk_install!!
        }
        _apk_install =
            ImageVector.Builder(
                name = "apk_install",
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
                        moveTo(4f, 22f)
                        quadTo(3.18f, 22f, 2.59f, 21.41f)
                        reflectiveQuadTo(2f, 20f)
                        verticalLineTo(4f)
                        quadTo(2f, 3.17f, 2.59f, 2.59f)
                        reflectiveQuadTo(4f, 2f)
                        horizontalLineToRelative(8f)
                        lineToRelative(6f, 6f)
                        verticalLineToRelative(4.25f)
                        horizontalLineTo(16f)
                        verticalLineTo(9f)
                        horizontalLineTo(11f)
                        verticalLineTo(4f)
                        horizontalLineTo(4f)
                        verticalLineTo(20f)
                        horizontalLineTo(15f)
                        verticalLineToRelative(2f)
                        horizontalLineTo(4f)
                        close()
                        moveTo(4f, 20f)
                        verticalLineTo(12.25f)
                        verticalLineTo(9f)
                        verticalLineTo(4f)
                        verticalLineTo(20f)
                        close()
                        moveTo(5f, 19f)
                        quadTo(5.1f, 17.77f, 5.75f, 16.75f)
                        reflectiveQuadToRelative(1.7f, -1.63f)
                        lineTo(6.5f, 13.43f)
                        quadToRelative(0f, -0.03f, 0.1f, -0.38f)
                        quadTo(6.73f, 13f, 6.84f, 13f)
                        reflectiveQuadTo(7f, 13.13f)
                        lineToRelative(0.98f, 1.75f)
                        quadToRelative(0.5f, -0.2f, 1f, -0.31f)
                        reflectiveQuadTo(10f, 14.45f)
                        reflectiveQuadToRelative(1.03f, 0.11f)
                        reflectiveQuadToRelative(1f, 0.31f)
                        lineTo(13f, 13.13f)
                        quadToRelative(0f, 0f, 0.38f, -0.1f)
                        quadToRelative(0.13f, 0.05f, 0.15f, 0.18f)
                        reflectiveQuadTo(13.5f, 13.43f)
                        lineToRelative(-0.95f, 1.7f)
                        quadToRelative(1.05f, 0.6f, 1.7f, 1.63f)
                        reflectiveQuadTo(15f, 19f)
                        horizontalLineTo(5f)
                        close()
                        moveTo(8.1f, 17.35f)
                        quadTo(8.25f, 17.2f, 8.25f, 17f)
                        reflectiveQuadTo(8.1f, 16.65f)
                        reflectiveQuadTo(7.75f, 16.5f)
                        reflectiveQuadTo(7.4f, 16.65f)
                        reflectiveQuadTo(7.25f, 17f)
                        reflectiveQuadTo(7.4f, 17.35f)
                        reflectiveQuadTo(7.75f, 17.5f)
                        reflectiveQuadTo(8.1f, 17.35f)
                        close()
                        moveToRelative(4.5f, 0f)
                        quadTo(12.75f, 17.2f, 12.75f, 17f)
                        reflectiveQuadTo(12.6f, 16.65f)
                        reflectiveQuadTo(12.25f, 16.5f)
                        reflectiveQuadTo(11.9f, 16.65f)
                        reflectiveQuadTo(11.75f, 17f)
                        reflectiveQuadToRelative(0.15f, 0.35f)
                        reflectiveQuadToRelative(0.35f, 0.15f)
                        reflectiveQuadTo(12.6f, 17.35f)
                        close()
                        moveTo(20f, 22f)
                        lineTo(16f, 18f)
                        lineToRelative(1.4f, -1.43f)
                        lineTo(19f, 18.15f)
                        verticalLineTo(14f)
                        horizontalLineToRelative(2f)
                        verticalLineToRelative(4.15f)
                        lineToRelative(1.6f, -1.57f)
                        lineTo(24f, 18f)
                        lineToRelative(-4f, 4f)
                        close()
                    }
                }
                .build()
        return _apk_install!!
    }

private var _apk_install: ImageVector? = null
