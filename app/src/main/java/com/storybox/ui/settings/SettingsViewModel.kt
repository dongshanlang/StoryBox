package com.storybox.ui.settings

import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storybox.AppContainer
import com.storybox.core.log.AppLog
import com.storybox.domain.model.AppSetting
import com.storybox.playback.SleepTimerOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val loading: Boolean = true,
    val speed: Float = 1.0f,
    val defaultSleepTimer: SleepTimerOption = SleepTimerOption.OFF,
    val parentLockEnabled: Boolean = true,
    val notificationGranted: Boolean = true,
    val versionName: String = ""
)

sealed interface SettingsEvent {
    data class SelectSpeed(val speed: Float) : SettingsEvent
    data class SelectDefaultTimer(val option: SleepTimerOption) : SettingsEvent
    data class SetParentLock(val enabled: Boolean) : SettingsEvent
    data object RefreshNotification : SettingsEvent
    data object OpenNotificationSettings : SettingsEvent
    data object Back : SettingsEvent
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val notificationGranted = MutableStateFlow(readNotificationEnabled())

    val state: StateFlow<SettingsUiState> = combine(
        container.settingRepository.observe(),
        notificationGranted
    ) { setting, granted ->
        val current = setting ?: AppSetting()
        SettingsUiState(
            loading = setting == null,
            speed = current.playbackSpeed,
            defaultSleepTimer = SleepTimerOption.fromPersist(current.defaultSleepTimer),
            parentLockEnabled = current.parentLockEnabled,
            notificationGranted = granted,
            versionName = container.versionName
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = SettingsUiState(
            notificationGranted = notificationGranted.value,
            versionName = container.versionName
        )
    )

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.SelectSpeed -> updateSafely {
                container.settingRepository.updateSpeed(event.speed)
            }
            is SettingsEvent.SelectDefaultTimer -> updateSafely {
                container.settingRepository.updateDefaultSleepTimer(event.option.persistValue)
            }
            is SettingsEvent.SetParentLock -> updateSafely {
                container.settingRepository.updateParentLockEnabled(event.enabled)
            }
            SettingsEvent.RefreshNotification -> {
                notificationGranted.value = readNotificationEnabled()
            }
            SettingsEvent.OpenNotificationSettings,
            SettingsEvent.Back -> Unit // 导航/系统设置跳转由 Route 处理
        }
    }

    private fun readNotificationEnabled(): Boolean {
        return try {
            NotificationManagerCompat.from(container.appContext).areNotificationsEnabled()
        } catch (e: Exception) {
            AppLog.w(TAG, "read notification permission failed", e)
            true
        }
    }

    private fun updateSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "update setting failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "SettingsViewModel"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
