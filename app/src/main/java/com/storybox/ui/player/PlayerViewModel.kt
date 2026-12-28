package com.storybox.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storybox.AppContainer
import com.storybox.playback.PlaybackUiState
import com.storybox.playback.SleepTimerOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerScreenState(
    val playback: PlaybackUiState = PlaybackUiState(),
    val showSpeedDialog: Boolean = false,
    val showTimerDialog: Boolean = false,
    val timerFinished: Boolean = false
)

sealed interface PlayerEvent {
    data object Back : PlayerEvent
    data object OpenAlbum : PlayerEvent
    data object TogglePlayPause : PlayerEvent
    data object Previous : PlayerEvent
    data object Next : PlayerEvent
    data class SeekToFraction(val fraction: Float) : PlayerEvent
    data object ShowSpeedDialog : PlayerEvent
    data object DismissSpeedDialog : PlayerEvent
    data class SelectSpeed(val speed: Float) : PlayerEvent
    data object ShowTimerDialog : PlayerEvent
    data object DismissTimerDialog : PlayerEvent
    data class SelectTimer(val option: SleepTimerOption) : PlayerEvent
    data object SkipError : PlayerEvent
    data object TimerMessageShown : PlayerEvent
}

class PlayerViewModel(private val container: AppContainer) : ViewModel() {

    private data class Overlay(
        val showSpeedDialog: Boolean = false,
        val showTimerDialog: Boolean = false,
        val timerFinished: Boolean = false
    )

    private val overlay = MutableStateFlow(Overlay())

    init {
        viewModelScope.launch {
            container.playbackRuntime.sleepTimerFinished.collect {
                overlay.update { it.copy(timerFinished = true) }
            }
        }
    }

    val state: StateFlow<PlayerScreenState> = combine(
        container.playbackConnection.state,
        overlay
    ) { playback, ov ->
        PlayerScreenState(
            playback = playback,
            showSpeedDialog = ov.showSpeedDialog,
            showTimerDialog = ov.showTimerDialog,
            timerFinished = ov.timerFinished
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = PlayerScreenState(playback = container.playbackConnection.state.value)
    )

    fun onEvent(event: PlayerEvent) {
        val playback = container.playbackConnection
        when (event) {
            PlayerEvent.Back, PlayerEvent.OpenAlbum -> Unit // 导航由 Route 处理
            PlayerEvent.TogglePlayPause -> playback.togglePlayPause()
            PlayerEvent.Previous -> playback.previous()
            PlayerEvent.Next -> playback.next()
            is PlayerEvent.SeekToFraction -> {
                val duration = state.value.playback.durationMs
                if (duration > 0L) {
                    playback.seekTo((duration * event.fraction).toLong())
                }
            }
            PlayerEvent.ShowSpeedDialog -> overlay.update { it.copy(showSpeedDialog = true) }
            PlayerEvent.DismissSpeedDialog -> overlay.update { it.copy(showSpeedDialog = false) }
            is PlayerEvent.SelectSpeed -> {
                overlay.update { it.copy(showSpeedDialog = false) }
                viewModelScope.launch { playback.setSpeed(event.speed) }
            }
            PlayerEvent.ShowTimerDialog -> overlay.update { it.copy(showTimerDialog = true) }
            PlayerEvent.DismissTimerDialog -> overlay.update { it.copy(showTimerDialog = false) }
            is PlayerEvent.SelectTimer -> {
                overlay.update { it.copy(showTimerDialog = false) }
                viewModelScope.launch { playback.setSleepTimer(event.option) }
            }
            PlayerEvent.SkipError -> skipError()
            PlayerEvent.TimerMessageShown -> overlay.update { it.copy(timerFinished = false) }
        }
    }

    private fun skipError() {
        val playback = container.playbackConnection
        val current = state.value.playback
        if (current.trackId == null) {
            playback.clearError()
            return
        }
        if (current.hasNext) {
            playback.next()
        } else {
            playback.seekTo(0L)
            playback.togglePlayPause()
        }
        playback.clearError()
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
