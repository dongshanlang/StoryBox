package com.storybox.playback

import com.storybox.core.log.AppLog
import com.storybox.domain.repository.PlayRecordRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

data class ProgressSnapshot(
    val trackId: Long,
    val positionMs: Long,
    val durationMs: Long
)

fun interface ProgressSnapshotProvider {
    fun snapshot(): ProgressSnapshot?
}

/**
 * 播放进度保存：
 * - 每 [intervalMs]（默认 5s）采样一次；
 * - 去重写入：同曲目位置变化 < 1s 且完成状态未变时不写库；
 * - 95% 判定完成：写 position=0、isCompleted=true、updated_at=now；
 * - 切集前由调用方先调用 [saveNow] 保存旧集。
 */
class ProgressSaver(
    private val repository: PlayRecordRepository,
    private val scope: CoroutineScope,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS
) {
    private var loopJob: Job? = null
    private var lastSavedTrackId: Long? = null
    private var lastSavedPosition: Long = -1L
    private var lastSavedCompleted: Boolean = false

    fun start(provider: ProgressSnapshotProvider) {
        loopJob?.cancel()
        loopJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                val snapshot = try {
                    provider.snapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.e(TAG, "read playback snapshot failed", e)
                    null
                } ?: continue
                saveSnapshot(snapshot)
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
    }

    suspend fun saveNow(provider: ProgressSnapshotProvider) {
        val snapshot = try {
            provider.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "read playback snapshot failed", e)
            null
        } ?: return
        saveSnapshot(snapshot)
    }

    suspend fun saveSnapshot(snapshot: ProgressSnapshot) {
        val position = snapshot.positionMs.coerceAtLeast(0L)
        val duration = snapshot.durationMs.coerceAtLeast(0L)
        val completed = duration > 0L && position * 100L >= duration * 95L
        val storedPosition = if (completed) 0L else position
        if (!shouldPersist(snapshot.trackId, storedPosition, completed)) return
        lastSavedTrackId = snapshot.trackId
        lastSavedPosition = storedPosition
        lastSavedCompleted = completed
        repository.save(snapshot.trackId, storedPosition, duration, completed)
    }

    private fun shouldPersist(trackId: Long, position: Long, completed: Boolean): Boolean {
        if (lastSavedTrackId != trackId) return true
        if (lastSavedCompleted != completed) return true
        return abs(position - lastSavedPosition) >= MIN_POSITION_DELTA_MS
    }

    companion object {
        private const val TAG = "ProgressSaver"
        const val DEFAULT_INTERVAL_MS = 5_000L
        const val MIN_POSITION_DELTA_MS = 1_000L
    }
}
