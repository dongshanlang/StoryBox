package com.storybox.domain.model

data class Album(
    val id: Long = 0,
    val name: String,
    val coverUri: String? = null,
    val description: String = "",
    val ageRange: String = "",
    val tags: List<String> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)

data class Track(
    val id: Long = 0,
    val albumId: Long? = null,
    val title: String,
    val fileUri: String,
    val fileName: String,
    val durationMs: Long? = null,
    val sortIndex: Int = 0,
    val fileSize: Long = 0,
    val lastModified: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)

data class PlayRecord(
    val id: Long = 0,
    val trackId: Long,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isCompleted: Boolean = false,
    val updatedAt: Long = 0
)

data class AppSetting(
    val playbackSpeed: Float = 1.0f,
    val defaultSleepTimer: String = "OFF",
    val parentLockEnabled: Boolean = true,
    val sleepTimerDeadline: Long? = null,
    val updatedAt: Long = 0
)

data class AlbumProgressRow(
    val albumId: Long,
    val totalCount: Int,
    val unknownDurationCount: Int,
    val completedCount: Int,
    val completedDurationMs: Long,
    val totalDurationMs: Long
)

data class AlbumProgress(
    val albumId: Long,
    val totalCount: Int,
    val completedCount: Int,
    val percent: Int,
    val lastTrackId: Long? = null,
    val lastTrackTitle: String? = null,
    val lastTrackIndex: Int? = null,
    val lastPositionMs: Long? = null,
    val lastDurationMs: Long? = null,
    val lastPlayedAt: Long? = null,
    val lastCompleted: Boolean = false
) {
    val hasContinue: Boolean get() = lastTrackId != null
    val finished: Boolean get() = totalCount > 0 && completedCount >= totalCount
}
