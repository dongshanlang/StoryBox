package com.storybox.ui.util

import java.util.Locale

object TimeFormat {

    /** 时长统一格式：不足 1 小时为 mm:ss，否则 h:mm:ss。 */
    fun duration(ms: Long): String {
        val totalSeconds = ms.coerceAtLeast(0L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** 播放倍速展示：0.75 → "0.75x"，1.0 → "1.0x"。 */
    fun speed(speed: Float): String {
        val text = if (speed * 10f == (speed * 10f).toInt().toFloat()) {
            String.format(Locale.US, "%.1f", speed)
        } else {
            String.format(Locale.US, "%.2f", speed)
        }
        return "${text}x"
    }
}
