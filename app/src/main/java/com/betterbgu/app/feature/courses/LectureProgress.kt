package com.betterbgu.app.feature.courses

internal data class LectureProgress(val fraction: Float?, val label: String) {
    companion object {
        fun from(positionMs: Long, durationMs: Long): LectureProgress {
            val position = positionMs.coerceAtLeast(0L)
            if (durationMs <= 0L) return LectureProgress(null, "Resume")
            val remaining = (durationMs - position).coerceAtLeast(0L)
            val minutes = remaining / 60_000 + if (remaining % 60_000 == 0L) 0 else 1
            val label = when {
                minutes == 0L -> "Resume"
                minutes < 60 -> "$minutes min left"
                minutes % 60 == 0L -> "${minutes / 60}h left"
                else -> "${minutes / 60}h ${minutes % 60}m left"
            }
            return LectureProgress((position.toFloat() / durationMs).coerceIn(0f, 1f), label)
        }
    }
}
