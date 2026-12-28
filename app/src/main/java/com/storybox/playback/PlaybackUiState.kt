package com.storybox.playback

import kotlinx.coroutines.flow.StateFlow

enum class SleepTimerOption(val persistValue: String, val durationMs: Long?) {
    OFF("OFF", null),
    MIN15("15", 15 * 60_000L),
    MIN30("30", 30 * 60_000L),
    MIN45("45", 45 * 60_000L),
    MIN60("60", 60 * 60_000L),
    TRACK_END("TRACK_END", null);

    companion object {
        fun fromPersist(value: String?): SleepTimerOption =
            entries.firstOrNull { it.persistValue == value } ?: OFF
    }
}

sealed interface SleepTimerState {
    data object Off : SleepTimerState
    data class Countdown(val remainMs: Long, val option: SleepTimerOption) : SleepTimerState
    data class TrackEnd(val trackId: Long?) : SleepTimerState
}

data class PlayerErrorState(
    val trackId: Long?,
    val message: String
)

data class PlaybackUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val trackId: Long? = null,
    val albumId: Long? = null,
    val albumTitle: String? = null,
    val trackTitle: String? = null,
    val coverUri: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
    val queueSize: Int = 0,
    val queueIndex: Int = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val error: PlayerErrorState? = null
) {
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

interface PlaybackRepository {
    val state: StateFlow<PlaybackUiState>
    fun connect()
    fun disconnect()
    suspend fun playAlbum(albumId: Long, startTrackId: Long? = null, positionMs: Long? = null)
    suspend fun playTrack(trackId: Long)
    fun togglePlayPause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    suspend fun setSpeed(speed: Float)
    suspend fun setSleepTimer(option: SleepTimerOption)
    fun clearSleepTimer()
    fun clearError()
    fun release()
}
