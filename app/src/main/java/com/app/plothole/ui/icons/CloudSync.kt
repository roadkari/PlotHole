package com.app.plothole.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object PlotHoleIcons

@Suppress("CheckReturnValue")
val PlotHoleIcons.CloudSync: ImageVector
    get() {
        if (_cloud_sync != null) {
            return _cloud_sync!!
        }
        _cloud_sync =
            ImageVector.Builder(
                name = "cloud_sync",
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
                        pathFillType = PathFillType.Companion.NonZero,
                    ) {
                        moveTo(4f, 20f)
                        verticalLineTo(18f)
                        horizontalLineTo(6.73f)
                        quadToRelative(-1.28f, -1.1f, -2f, -2.65f)
                        reflectiveQuadTo(4f, 12f)
                        quadTo(4f, 9.2f, 5.7f, 7.06f)
                        reflectiveQuadTo(10f, 4.25f)
                        verticalLineToRelative(2.1f)
                        quadTo(8.25f, 6.97f, 7.13f, 8.51f)
                        reflectiveQuadTo(6f, 12f)
                        quadToRelative(0f, 1.35f, 0.54f, 2.49f)
                        quadTo(7.08f, 15.63f, 8f, 16.45f)
                        verticalLineTo(14f)
                        horizontalLineToRelative(2f)
                        verticalLineToRelative(6f)
                        horizontalLineTo(4f)
                        close()
                        moveToRelative(11f, 0f)
                        quadToRelative(-1.25f, 0f, -2.13f, -0.88f)
                        reflectiveQuadTo(12f, 17f)
                        quadToRelative(0f, -1.2f, 0.83f, -2.06f)
                        reflectiveQuadToRelative(2.03f, -0.91f)
                        quadToRelative(0.42f, -0.9f, 1.26f, -1.46f)
                        reflectiveQuadTo(18f, 12f)
                        quadToRelative(1.33f, 0f, 2.29f, 0.86f)
                        quadToRelative(0.96f, 0.86f, 1.16f, 2.14f)
                        quadToRelative(1.05f, 0f, 1.8f, 0.72f)
                        reflectiveQuadTo(24f, 17.48f)
                        quadToRelative(0f, 1.05f, -0.72f, 1.79f)
                        reflectiveQuadTo(21.5f, 20f)
                        horizontalLineTo(15f)
                        close()
                        moveToRelative(2.9f, -9f)
                        quadTo(17.73f, 9.98f, 17.23f, 9.1f)
                        reflectiveQuadTo(16f, 7.55f)
                        verticalLineTo(10f)
                        horizontalLineTo(14f)
                        verticalLineTo(4f)
                        horizontalLineToRelative(6f)
                        verticalLineTo(6f)
                        horizontalLineTo(17.28f)
                        quadToRelative(1.07f, 0.95f, 1.76f, 2.22f)
                        reflectiveQuadTo(19.93f, 11f)
                        horizontalLineTo(17.9f)
                        close()
                        moveTo(15f, 18f)
                        horizontalLineToRelative(6.5f)
                        quadToRelative(0.2f, 0f, 0.35f, -0.15f)
                        reflectiveQuadTo(22f, 17.5f)
                        reflectiveQuadTo(21.85f, 17.15f)
                        reflectiveQuadTo(21.5f, 17f)
                        horizontalLineTo(19.75f)
                        verticalLineTo(15.75f)
                        quadToRelative(0f, -0.72f, -0.51f, -1.24f)
                        reflectiveQuadTo(18f, 14f)
                        quadToRelative(-0.72f, 0f, -1.24f, 0.51f)
                        quadToRelative(-0.51f, 0.51f, -0.51f, 1.24f)
                        verticalLineTo(16f)
                        horizontalLineTo(15f)
                        quadToRelative(-0.42f, 0f, -0.71f, 0.29f)
                        reflectiveQuadTo(14f, 17f)
                        reflectiveQuadToRelative(0.29f, 0.71f)
                        reflectiveQuadTo(15f, 18f)
                        close()
                        moveToRelative(3f, -2f)
                        close()
                    }
                }
                .build()
        return _cloud_sync!!
    }

private var _cloud_sync: ImageVector? = null
