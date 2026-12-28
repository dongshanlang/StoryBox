package com.storybox.playback

import com.storybox.core.log.AppLog
import com.storybox.core.time.TimeSource
import com.storybox.domain.repository.SettingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 定时关闭控制器（由 Service 持有）：
 * - OFF / 15 / 30 / 45 / 60 分钟 / TRACK_END；
 * - 倒计时截止时间持久化到 app_setting.sleep_timer_deadline（0 表示 TRACK_END）；
 * - 到期调用 [onExpire]（暂停播放，不停止服务），状态回到 Off 并触发 [onFinished]；
 * - TRACK_END 依赖 ExoPlayer setPauseAtEndOfMediaItems(true)，到本集结束时由 Service 调用
 *   [handleTrackEndReached] 清理状态。
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val settingRepository: SettingRepository,
    private val clock: TimeSource,
    private val onExpire: () -> Unit,
    private val onPauseAtEndChanged: (Boolean) -> Unit = {},
    private val onStateChanged: (SleepTimerState) -> Unit = {},
    private val onFinished: () -> Unit = {}
) {
    private var job: Job? = null

    suspend fun start(option: SleepTimerOption) {
        job?.cancel()
        job = null
        when (option) {
            SleepTimerOption.OFF -> clear()
            SleepTimerOption.TRACK_END -> {
                onPauseAtEndChanged(true)
                persistDeadline(TRACK_END_DEADLINE)
                onStateChanged(SleepTimerState.TrackEnd(null))
            }
            else -> {
                val durationMs = requireNotNull(option.durationMs) { "选项 $option 缺少时长" }
                val deadline = clock.now() + durationMs
                persistDeadline(deadline)
                onPauseAtEndChanged(false)
                launchCountdown(deadline, option)
            }
        }
    }

    suspend fun clear() {
        job?.cancel()
        job = null
        onPauseAtEndChanged(false)
        persistDeadline(null)
        onStateChanged(SleepTimerState.Off)
    }

    /** 本集结束（TRACK_END）触发后由 Service 调用：清理定时状态并通知“定时已结束”。 */
    suspend fun handleTrackEndReached() {
        clear()
        onFinished()
    }

    /** Service 重建时恢复：deadline 为 0 表示 TRACK_END；> now 恢复倒计时；<= now 已过期直接清空。 */
    suspend fun restore() {
        val deadline = try {
            settingRepository.get().sleepTimerDeadline
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "read sleep timer deadline failed", e)
            null
        }
        when {
            deadline == null -> {
                job?.cancel()
                job = null
                onPauseAtEndChanged(false)
                onStateChanged(SleepTimerState.Off)
            }
            deadline == TRACK_END_DEADLINE -> {
                onPauseAtEndChanged(true)
                onStateChanged(SleepTimerState.TrackEnd(null))
            }
            deadline > clock.now() -> {
                val remain = deadline - clock.now()
                launchCountdown(deadline, optionForRemaining(remain))
            }
            else -> {
                persistDeadline(null)
                onPauseAtEndChanged(false)
                onStateChanged(SleepTimerState.Off)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun launchCountdown(deadline: Long, option: SleepTimerOption) {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                val remain = deadline - clock.now()
                if (remain <= 0L) {
                    onStateChanged(SleepTimerState.Off)
                    onPauseAtEndChanged(false)
                    persistDeadline(null)
                    onExpire()
                    onFinished()
                    break
                }
                onStateChanged(SleepTimerState.Countdown(remain, option))
                delay(minOf(remain, TICK_MS))
            }
        }
    }

    private suspend fun persistDeadline(deadline: Long?) {
        try {
            settingRepository.updateSleepTimerDeadline(deadline)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "persist sleep timer deadline failed", e)
        }
    }

    companion object {
        private const val TAG = "SleepTimerController"
        const val TRACK_END_DEADLINE = 0L
        private const val TICK_MS = 1_000L

        fun optionForRemaining(remainMs: Long): SleepTimerOption {
            val countdownOptions = SleepTimerOption.entries.filter { it.durationMs != null }
            return countdownOptions.firstOrNull { it.durationMs!! >= remainMs } ?: SleepTimerOption.MIN60
        }
    }
}
