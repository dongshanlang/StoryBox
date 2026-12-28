package com.storybox.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.storybox.R
import com.storybox.core.log.AppLog
import com.storybox.domain.repository.AlbumRepository
import com.storybox.domain.repository.PlayRecordRepository
import com.storybox.domain.repository.SettingRepository
import com.storybox.domain.repository.TrackRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI 侧与播放服务的唯一桥梁（Application 级单例）：
 * 通过 MediaController 连接 PlaybackService，暴露 PlaybackUiState，并实现 PlaybackRepository。
 * 不直接持有 ExoPlayer。
 */
class PlaybackConnection(
    private val context: Context,
    private val playbackRuntime: PlaybackRuntime,
    private val albumRepository: AlbumRepository,
    private val trackRepository: TrackRepository,
    private val playRecordRepository: PlayRecordRepository,
    private val settingRepository: SettingRepository
) : PlaybackRepository {

    private val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(PlaybackUiState())
    override val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pollJob: Job? = null
    private var reconnectJob: Job? = null
    private var connectRequested: Boolean = false

    init {
        connectionScope.launch {
            settingRepository.observe().collect { setting ->
                setting?.playbackSpeed?.let { speed ->
                    _state.update { it.copy(speed = speed) }
                }
            }
        }
        connectionScope.launch {
            playbackRuntime.sleepTimerState.collect { timer ->
                _state.update { it.copy(sleepTimer = timer) }
            }
        }
    }

    // region 连接管理

    override fun connect() {
        connectRequested = true
        ensureController()
        startPolling()
    }

    override fun disconnect() {
        connectRequested = false
        pollJob?.cancel()
        pollJob = null
    }

    private fun ensureController() {
        if (controller != null || controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            if (controller != null) return@addListener
            try {
                val connected = future.get()
                controller = connected
                connected.addListener(controllerListener)
                _state.update { it.copy(connected = true) }
                refresh()
            } catch (e: Exception) {
                AppLog.e(TAG, "connect MediaController failed", e)
                controllerFuture = null
                _state.update { it.copy(connected = false) }
                if (connectRequested) scheduleReconnect()
            }
        }, MoreExecutors.directExecutor())
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = connectionScope.launch {
            delay(RECONNECT_DELAY_MS)
            if (connectRequested && controller == null && controllerFuture == null) {
                ensureController()
            }
        }
    }

    private suspend fun awaitController(timeoutMs: Long = CONNECT_TIMEOUT_MS): MediaController? {
        controller?.let { return it }
        ensureController()
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (controller == null && SystemClock.uptimeMillis() < deadline) {
            delay(50L)
        }
        return controller
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = connectionScope.launch {
            while (isActive) {
                refresh()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    // endregion

    // region 状态刷新

    private fun refresh() {
        val c = controller ?: return
        try {
            val item = c.currentMediaItem
            val mediaId = item?.mediaId?.toLongOrNull()
            val extras = item?.mediaMetadata?.extras
            val albumId = extras?.getLong(QueueBuilder.EXTRA_ALBUM_ID, 0L)?.takeIf { it > 0L }
            val playerDuration = c.duration.let { if (it == C.TIME_UNSET || it <= 0L) 0L else it }
            val duration = if (playerDuration > 0L) {
                playerDuration
            } else {
                extras?.getLong(QueueBuilder.EXTRA_DURATION_MS, 0L) ?: 0L
            }
            val rawPosition = c.currentPosition.coerceAtLeast(0L)
            val position = if (duration > 0L) rawPosition.coerceAtMost(duration) else rawPosition
            _state.update { old ->
                old.copy(
                    connected = true,
                    isPlaying = c.isPlaying,
                    trackId = mediaId,
                    albumId = albumId,
                    albumTitle = item?.mediaMetadata?.albumTitle?.toString(),
                    trackTitle = item?.mediaMetadata?.title?.toString(),
                    coverUri = extras?.getString(QueueBuilder.EXTRA_COVER_URI),
                    positionMs = position,
                    durationMs = duration,
                    speed = c.playbackParameters.speed,
                    queueSize = c.mediaItemCount,
                    queueIndex = c.currentMediaItemIndex.coerceAtLeast(0),
                    hasNext = c.hasNextMediaItem(),
                    hasPrevious = c.hasPreviousMediaItem()
                )
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "refresh playback state failed", e)
        }
    }

    private val controllerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            refresh()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            refresh()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            refresh()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            refresh()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            refresh()
        }

        override fun onPlayerError(error: PlaybackException) {
            AppLog.e(TAG, "player error code=${error.errorCodeName}", error)
            val message = context.getString(R.string.playback_error_generic)
            _state.update { old ->
                old.copy(isPlaying = false, error = PlayerErrorState(old.trackId, message))
            }
            refresh()
        }
    }

    // endregion

    // region PlaybackRepository 控制

    override suspend fun playAlbum(albumId: Long, startTrackId: Long?, positionMs: Long?) {
        val album = albumRepository.getById(albumId) ?: return
        val tracks = trackRepository.getByAlbumOnce(albumId)
        if (tracks.isEmpty()) return
        val items = QueueBuilder.build(albumId, album.name, album.coverUri, tracks)
        val startIndex = startTrackId
            ?.let { id -> tracks.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: 0
        val startPosition = (positionMs ?: resolveStartPosition(tracks[startIndex].id)).coerceAtLeast(0L)
        applyQueue(items, startIndex, startPosition)
    }

    override suspend fun playTrack(trackId: Long) {
        val track = trackRepository.getById(trackId) ?: return
        val albumId = track.albumId
        if (albumId != null) {
            val album = albumRepository.getById(albumId)
            val tracks = trackRepository.getByAlbumOnce(albumId)
            if (album != null && tracks.isNotEmpty()) {
                val items = QueueBuilder.build(albumId, album.name, album.coverUri, tracks)
                val index = tracks.indexOfFirst { it.id == trackId }.coerceAtLeast(0)
                applyQueue(items, index, resolveStartPosition(trackId))
                return
            }
        }
        val items = QueueBuilder.build(null, null, null, listOf(track))
        applyQueue(items, 0, resolveStartPosition(trackId))
    }

    private suspend fun resolveStartPosition(trackId: Long): Long {
        val record = playRecordRepository.getByTrack(trackId) ?: return 0L
        return if (record.isCompleted) 0L else record.positionMs.coerceAtLeast(0L)
    }

    private suspend fun applyQueue(items: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        withContext(Dispatchers.Main.immediate) {
            val c = awaitController() ?: return@withContext
            _state.update { it.copy(error = null) }
            c.sendCustomCommand(SessionCommand(PlaybackService.ACTION_SAVE_NOW, Bundle.EMPTY), Bundle.EMPTY)
            c.setMediaItems(items, startIndex, startPositionMs)
            c.prepare()
            c.play()
            applyDefaultSleepTimerIfNeeded(c)
        }
    }

    private suspend fun applyDefaultSleepTimerIfNeeded(c: MediaController) {
        if (playbackRuntime.sleepTimerState.value !is SleepTimerState.Off) return
        val option = try {
            SleepTimerOption.fromPersist(settingRepository.get().defaultSleepTimer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w(TAG, "read default sleep timer failed", e)
            SleepTimerOption.OFF
        }
        if (option != SleepTimerOption.OFF) {
            sendSleepTimerCommand(c, option)
        }
    }

    private fun sendSleepTimerCommand(c: MediaController, option: SleepTimerOption) {
        val args = Bundle().apply { putString(PlaybackService.ARG_SLEEP_TIMER, option.persistValue) }
        c.sendCustomCommand(SessionCommand(PlaybackService.ACTION_SET_SLEEP_TIMER, Bundle.EMPTY), args)
    }

    override fun togglePlayPause() {
        onMain {
            val c = controller ?: return@onMain
            if (c.isPlaying) {
                c.pause()
                return@onMain
            }
            if (c.playbackState == Player.STATE_ENDED) {
                c.seekTo(0, 0L)
                c.play()
                return@onMain
            }
            if (c.playbackState == Player.STATE_IDLE) {
                c.prepare()
            }
            val duration = c.duration
            if (duration != C.TIME_UNSET && duration > 0L &&
                c.currentPosition >= duration - END_OF_ITEM_TOLERANCE_MS &&
                c.hasNextMediaItem()
            ) {
                c.seekToNextMediaItem()
            }
            c.play()
        }
    }

    override fun next() {
        onMain {
            val c = controller ?: return@onMain
            if (!c.hasNextMediaItem()) return@onMain
            c.sendCustomCommand(SessionCommand(PlaybackService.ACTION_SAVE_NOW, Bundle.EMPTY), Bundle.EMPTY)
            c.seekToNextMediaItem()
            if (c.playbackState == Player.STATE_IDLE || _state.value.error != null) {
                _state.update { it.copy(error = null) }
                c.prepare()
                c.play()
            }
        }
    }

    override fun previous() {
        onMain {
            val c = controller ?: return@onMain
            if (!c.hasPreviousMediaItem()) return@onMain
            c.sendCustomCommand(SessionCommand(PlaybackService.ACTION_SAVE_NOW, Bundle.EMPTY), Bundle.EMPTY)
            c.seekToPreviousMediaItem()
        }
    }

    override fun seekTo(positionMs: Long) {
        onMain {
            val c = controller ?: return@onMain
            val duration = c.duration
            val target = if (duration != C.TIME_UNSET && duration > 0L) {
                positionMs.coerceIn(0L, duration)
            } else {
                positionMs.coerceAtLeast(0L)
            }
            c.seekTo(target)
        }
    }

    override fun seekBy(deltaMs: Long) {
        onMain {
            val c = controller ?: return@onMain
            seekTo(c.currentPosition + deltaMs)
        }
    }

    override suspend fun setSpeed(speed: Float) {
        settingRepository.updateSpeed(speed.coerceIn(SettingsObserver.MIN_SPEED, SettingsObserver.MAX_SPEED))
    }

    override suspend fun setSleepTimer(option: SleepTimerOption) {
        withContext(Dispatchers.Main.immediate) {
            val c = awaitController() ?: return@withContext
            sendSleepTimerCommand(c, option)
        }
    }

    override fun clearSleepTimer() {
        onMain {
            val c = controller ?: return@onMain
            sendSleepTimerCommand(c, SleepTimerOption.OFF)
        }
    }

    override fun clearError() {
        _state.update { it.copy(error = null) }
    }

    override fun release() {
        onMain {
            connectRequested = false
            pollJob?.cancel()
            pollJob = null
            controller?.release()
            controller = null
            controllerFuture = null
            _state.value = PlaybackUiState()
        }
    }

    // endregion

    companion object {
        private const val TAG = "PlaybackConnection"
        private const val POLL_INTERVAL_MS = 500L
        private const val CONNECT_TIMEOUT_MS = 5_000L
        private const val RECONNECT_DELAY_MS = 2_000L
        private const val END_OF_ITEM_TOLERANCE_MS = 300L
    }
}
