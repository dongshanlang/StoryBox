package com.storybox.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.storybox.R
import com.storybox.StoryBoxApp
import com.storybox.core.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 进程内唯一 ExoPlayer 的宿主：
 * - 负责 MediaSession、通知与后台/锁屏播放；
 * - 拥有 ProgressSaver、SleepTimerController、SettingsObserver、StoryAudioFocusManager；
 * - UI 只通过 PlaybackConnection（MediaController）观察状态与下发控制命令。
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var container: com.storybox.AppContainer
    private lateinit var runtime: PlaybackRuntime
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null

    private lateinit var progressSaver: ProgressSaver
    private lateinit var sleepTimerController: SleepTimerController
    private lateinit var settingsObserver: SettingsObserver
    private lateinit var audioFocusManager: StoryAudioFocusManager
    private lateinit var snapshotProvider: ProgressSnapshotProvider

    private var currentTrackId: Long? = null
    private var currentTrackDurationMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        container = (application as StoryBoxApp).container
        runtime = container.playbackRuntime

        setMediaNotificationProvider(createNotificationProvider())
        ensureNotificationChannel()

        player = PlaybackModule.createPlayer(this)
        snapshotProvider = ProgressSnapshotProvider { readSnapshot() }
        progressSaver = ProgressSaver(container.playRecordRepository, serviceScope)
        audioFocusManager = StoryAudioFocusManager(
            audioManager = getSystemService(AudioManager::class.java),
            onPause = { player.pause() },
            onDuck = { ducked -> player.volume = if (ducked) DUCK_VOLUME else 1.0f }
        )
        settingsObserver = SettingsObserver(container.settingRepository, serviceScope) { speed ->
            player.setPlaybackParameters(PlaybackParameters(speed))
        }
        sleepTimerController = SleepTimerController(
            scope = serviceScope,
            settingRepository = container.settingRepository,
            clock = container.clock,
            onExpire = { player.pause() },
            onPauseAtEndChanged = { enabled -> player.pauseAtEndOfMediaItems = enabled },
            onStateChanged = { state -> runtime.sleepTimerState.value = state },
            onFinished = { runtime.notifyTimerFinished() }
        )

        player.addListener(playerListener)
        session = PlaybackModule.createSession(this, player, sessionCallback)
        progressSaver.start(snapshotProvider)
        settingsObserver.start()

        serviceScope.launch {
            try {
                container.settingRepository.initIfAbsent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "init default settings failed", e)
            }
            sleepTimerController.restore()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val snapshot = readSnapshot()
        if (snapshot != null) {
            container.applicationScope.launch { progressSaver.saveSnapshot(snapshot) }
        }
        if (!player.playWhenReady) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        val snapshot = readSnapshot()
        if (snapshot != null) {
            container.applicationScope.launch { progressSaver.saveSnapshot(snapshot) }
        }
        player.removeListener(playerListener)
        progressSaver.stop()
        settingsObserver.stop()
        sleepTimerController.stop()
        audioFocusManager.abandon()
        session?.run {
            player.release()
            release()
        }
        session = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationProvider(): DefaultMediaNotificationProvider {
        return DefaultMediaNotificationProvider(
            this,
            object : DefaultMediaNotificationProvider.NotificationIdProvider {
                override fun getNotificationId(session: MediaSession): Int =
                    DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID
            },
            NOTIFICATION_CHANNEL_ID,
            R.string.notification_channel_playback
        )
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun readSnapshot(): ProgressSnapshot? {
        val trackId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return null
        val duration = player.duration.let { if (it == C.TIME_UNSET || it < 0L) 0L else it }
        if (duration > 0L && trackId == currentTrackId) {
            currentTrackDurationMs = duration
        }
        val position = player.currentPosition.coerceAtLeast(0L)
        return ProgressSnapshot(
            trackId = trackId,
            positionMs = if (duration > 0L) position.coerceAtMost(duration) else position,
            durationMs = duration
        )
    }

    private fun saveProgressAsync() {
        val snapshot = try {
            snapshotProvider.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "capture snapshot failed", e)
            null
        } ?: return
        serviceScope.launch { progressSaver.saveSnapshot(snapshot) }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                if (!audioFocusManager.hasFocus() && !audioFocusManager.request()) {
                    player.pause()
                }
            } else if (!player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
                saveProgressAsync()
                audioFocusManager.abandon()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                if (runtime.sleepTimerState.value is SleepTimerState.TrackEnd) {
                    serviceScope.launch {
                        if (player.hasNextMediaItem()) {
                            player.seekToNextMediaItem()
                        }
                        sleepTimerController.handleTrackEndReached()
                    }
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val newId = mediaItem?.mediaId?.toLongOrNull()
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                currentTrackId != null && currentTrackId != newId
            ) {
                val previousId = currentTrackId!!
                val previousDuration = currentTrackDurationMs
                if (previousDuration > 0L) {
                    serviceScope.launch {
                        progressSaver.saveSnapshot(
                            ProgressSnapshot(previousId, previousDuration, previousDuration)
                        )
                    }
                }
            }
            currentTrackId = newId
            currentTrackDurationMs = mediaItem
                ?.mediaMetadata
                ?.extras
                ?.getLong(QueueBuilder.EXTRA_DURATION_MS, 0L)
                ?: 0L
        }

        override fun onPlayerError(error: PlaybackException) {
            val trackId = player.currentMediaItem?.mediaId
            AppLog.e(TAG, "playback error code=${error.errorCodeName} trackId=$trackId", error)
        }
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            // 不要使用已废弃的 super.onConnect()：它返回空的 Player.Commands，
            // 会导致 MediaController 无法执行 setMediaItems/prepare/play。
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(ACTION_SAVE_NOW, Bundle.EMPTY))
                .add(SessionCommand(ACTION_SET_SLEEP_TIMER, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            return when (customCommand.customAction) {
                ACTION_SAVE_NOW -> {
                    saveProgressAsync()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_SET_SLEEP_TIMER -> {
                    val option = SleepTimerOption.fromPersist(args.getString(ARG_SLEEP_TIMER))
                    serviceScope.launch { sleepTimerController.start(option) }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                else -> Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
        }
    }

    companion object {
        private const val TAG = "PlaybackService"
        private const val DUCK_VOLUME = 0.3f
        const val NOTIFICATION_CHANNEL_ID = "playback"
        const val ACTION_SAVE_NOW = "com.storybox.action.SAVE_NOW"
        const val ACTION_SET_SLEEP_TIMER = "com.storybox.action.SET_SLEEP_TIMER"
        const val ARG_SLEEP_TIMER = "sleep_timer"
    }
}
