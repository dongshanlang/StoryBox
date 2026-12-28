package com.storybox.playback

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 进程内播放运行时共享状态：Service 写入，PlaybackConnection 读取并合并到 PlaybackUiState。
 * 仅保存在内存中；跨进程恢复依赖 app_setting.sleep_timer_deadline。
 */
class PlaybackRuntime {
    val sleepTimerState: MutableStateFlow<SleepTimerState> = MutableStateFlow(SleepTimerState.Off)

    /** 定时关闭触发（倒计时到期或本集结束暂停）后的瞬时事件，用于播放页 Snackbar。 */
    val sleepTimerFinished: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)

    fun notifyTimerFinished() {
        sleepTimerState.value = SleepTimerState.Off
        sleepTimerFinished.tryEmit(Unit)
    }
}
