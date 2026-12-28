package com.storybox.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * material-icons-core 未提供暂停/上一集/下一集图标，这里用简单路径自绘，避免引入体积较大的 extended 图标包。
 */
val PauseIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Pause",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 5f)
            horizontalLineTo(10f)
            verticalLineTo(19f)
            horizontalLineTo(6f)
            close()
            moveTo(14f, 5f)
            horizontalLineTo(18f)
            verticalLineTo(19f)
            horizontalLineTo(14f)
            close()
        }
    }.build()
}

val SkipNextIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SkipNext",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 5f)
            lineTo(16f, 12f)
            lineTo(6f, 19f)
            close()
            moveTo(17f, 5f)
            horizontalLineTo(19f)
            verticalLineTo(19f)
            horizontalLineTo(17f)
            close()
        }
    }.build()
}

val SkipPreviousIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SkipPrevious",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(5f, 5f)
            horizontalLineTo(7f)
            verticalLineTo(19f)
            horizontalLineTo(5f)
            close()
            moveTo(18f, 5f)
            lineTo(18f, 19f)
            lineTo(8f, 12f)
            close()
        }
    }.build()
}
