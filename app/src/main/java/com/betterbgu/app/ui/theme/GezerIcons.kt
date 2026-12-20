package com.betterbgu.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom Material-3-styled 24dp carrot icons for the BGU Gezer ("גזר") tab and empty/setup states.
 * Both [CarrotOutlined] and [CarrotFilled] share identical geometry so tab selection transitions
 * cleanly without shifting pixels.
 */
object GezerIcons {

    val CarrotOutlined: ImageVector by lazy {
        ImageVector.Builder(
            name = "GezerCarrotOutlined",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            val ink = SolidColor(Color.Black)

            // Tapered carrot body (rounded crown at top-right, soft tip at bottom-left)
            path(
                stroke = ink,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11.6f, 7.2f)
                curveTo(13.9f, 5.5f, 18.5f, 10.1f, 16.8f, 12.4f)
                curveTo(14.5f, 15.6f, 9.2f, 19.2f, 4.6f, 20.8f)
                curveTo(3.5f, 21.1f, 2.9f, 20.5f, 3.2f, 19.4f)
                curveTo(4.8f, 14.8f, 8.4f, 9.5f, 11.6f, 7.2f)
                close()
            }

            // Two subtle carrot surface notches
            path(
                stroke = ink,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(9.8f, 9.4f)
                lineTo(12.0f, 11.6f)
                moveTo(12.2f, 15.8f)
                lineTo(10.0f, 13.6f)
            }

            // Three leafy stems at top-right crown
            path(
                stroke = ink,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(15.7f, 8.3f)
                lineTo(20.6f, 3.4f)
                moveTo(15.3f, 7.7f)
                quadTo(15.6f, 4.8f, 16.7f, 2.9f)
                moveTo(16.3f, 8.7f)
                quadTo(19.2f, 8.4f, 21.1f, 7.3f)
            }
        }.build()
    }

    val CarrotFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "GezerCarrotFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            val ink = SolidColor(Color.Black)

            // Filled carrot body matching CarrotOutlined geometry
            path(
                fill = ink,
                stroke = ink,
                strokeLineWidth = 1.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11.6f, 7.2f)
                curveTo(13.9f, 5.5f, 18.5f, 10.1f, 16.8f, 12.4f)
                curveTo(14.5f, 15.6f, 9.2f, 19.2f, 4.6f, 20.8f)
                curveTo(3.5f, 21.1f, 2.9f, 20.5f, 3.2f, 19.4f)
                curveTo(4.8f, 14.8f, 8.4f, 9.5f, 11.6f, 7.2f)
                close()
            }

            // Leafy stems at top-right crown
            path(
                stroke = ink,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(15.7f, 8.3f)
                lineTo(20.6f, 3.4f)
                moveTo(15.3f, 7.7f)
                quadTo(15.6f, 4.8f, 16.7f, 2.9f)
                moveTo(16.3f, 8.7f)
                quadTo(19.2f, 8.4f, 21.1f, 7.3f)
            }
        }.build()
    }
}
