package com.storybox.playback

import com.storybox.core.log.AppLog
import com.storybox.domain.repository.SettingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 监听全局设置（app_setting.playback_speed），变化时把倍速应用到播放器。
 * 速度只存 app_setting，track 无 speed 字段。
 */
class SettingsObserver(
    private val settingRepository: SettingRepository,
    private val scope: CoroutineScope,
    private val applySpeed: (Float) -> Unit
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            settingRepository.observe()
                .map { it?.playbackSpeed ?: DEFAULT_SPEED }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                    AppLog.e(TAG, "observe settings failed", e)
                }
                .collect { speed -> applySpeed(speed.coerceIn(MIN_SPEED, MAX_SPEED)) }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        private const val TAG = "SettingsObserver"
        const val DEFAULT_SPEED = 1.0f
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2.0f
    }
}
