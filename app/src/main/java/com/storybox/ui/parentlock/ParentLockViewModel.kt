package com.storybox.ui.parentlock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storybox.core.log.AppLog
import com.storybox.core.time.TimeSource
import com.storybox.domain.parentlock.ParentLockCheck
import com.storybox.domain.parentlock.ParentLockController
import com.storybox.domain.repository.SettingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface ParentLockError {
    data object None : ParentLockError
    data object Empty : ParentLockError
    data class Wrong(val remainingAttempts: Int) : ParentLockError
    data class Cooldown(val remainMs: Long) : ParentLockError
}

data class ParentLockUiState(
    val visible: Boolean = false,
    val a: Int = 0,
    val b: Int = 0,
    val input: String = "",
    val error: ParentLockError = ParentLockError.None
)

sealed interface ParentLockDialogEvent {
    data class InputChange(val value: String) : ParentLockDialogEvent
    data object Submit : ParentLockDialogEvent
    data object Dismiss : ParentLockDialogEvent
}

/**
 * 家长锁门禁：UI 不得自行放行，所有受保护操作统一通过 [guard] 触发。
 * 仅在家长锁开启时弹题；关闭时直接执行。题目与答案只在内存校验，不落库。
 */
class ParentLockViewModel(
    private val settingRepository: SettingRepository,
    private val clock: TimeSource,
    private val controller: ParentLockController = ParentLockController()
) : ViewModel() {

    private val _state = MutableStateFlow(ParentLockUiState())
    val state: StateFlow<ParentLockUiState> = _state.asStateFlow()

    private var pendingAction: (suspend () -> Unit)? = null
    private var cooldownJob: Job? = null

    fun guard(action: suspend () -> Unit) {
        if (_state.value.visible) return
        viewModelScope.launch {
            val enabled = try {
                settingRepository.get().parentLockEnabled
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "read parent lock setting failed", e)
                true
            }
            if (!enabled) {
                action()
                return@launch
            }
            pendingAction = action
            val now = clock.now()
            controller.resetCooldownIfElapsed(now)
            val remain = controller.cooldownRemaining(now)
            val question = controller.currentQuestion()
            _state.value = ParentLockUiState(
                visible = true,
                a = question.a,
                b = question.b,
                input = "",
                error = if (remain > 0L) ParentLockError.Cooldown(remain) else ParentLockError.None
            )
            if (remain > 0L) startCooldownTicker()
        }
    }

    fun onEvent(event: ParentLockDialogEvent) {
        when (event) {
            is ParentLockDialogEvent.InputChange -> onInputChange(event.value)
            ParentLockDialogEvent.Submit -> submit()
            ParentLockDialogEvent.Dismiss -> dismiss()
        }
    }

    private fun onInputChange(value: String) {
        val filtered = value.filter { it.isDigit() }.take(MAX_INPUT_LENGTH)
        _state.update { current ->
            if (current.error is ParentLockError.Cooldown) {
                current.copy(input = filtered)
            } else {
                current.copy(input = filtered, error = ParentLockError.None)
            }
        }
    }

    private fun submit() {
        val current = _state.value
        if (!current.visible) return
        val now = clock.now()
        val remain = controller.cooldownRemaining(now)
        if (remain > 0L) {
            _state.update { it.copy(error = ParentLockError.Cooldown(remain)) }
            startCooldownTicker()
            return
        }
        if (current.input.isBlank()) {
            _state.update { it.copy(error = ParentLockError.Empty) }
            return
        }
        when (val result = controller.submit(current.input, now)) {
            ParentLockCheck.Correct -> {
                val action = pendingAction
                pendingAction = null
                cooldownJob?.cancel()
                cooldownJob = null
                _state.value = ParentLockUiState()
                if (action != null) {
                    viewModelScope.launch { action() }
                }
            }
            is ParentLockCheck.Wrong -> {
                val question = controller.currentQuestion()
                _state.update {
                    it.copy(
                        a = question.a,
                        b = question.b,
                        input = "",
                        error = ParentLockError.Wrong(result.remainingAttempts)
                    )
                }
            }
            is ParentLockCheck.Cooldown -> {
                _state.update {
                    it.copy(input = "", error = ParentLockError.Cooldown(result.remainMs))
                }
                startCooldownTicker()
            }
        }
    }

    private fun dismiss() {
        pendingAction = null
        controller.discardQuestion()
        cooldownJob?.cancel()
        cooldownJob = null
        _state.value = ParentLockUiState()
    }

    private fun startCooldownTicker() {
        if (cooldownJob?.isActive == true) return
        cooldownJob = viewModelScope.launch {
            while (isActive) {
                val now = clock.now()
                val remain = controller.cooldownRemaining(now)
                if (remain <= 0L) {
                    if (_state.value.visible) {
                        controller.resetCooldownIfElapsed(now)
                        val question = controller.currentQuestion()
                        _state.update {
                            it.copy(
                                a = question.a,
                                b = question.b,
                                input = "",
                                error = ParentLockError.None
                            )
                        }
                    }
                    break
                }
                if (_state.value.visible) {
                    _state.update { it.copy(error = ParentLockError.Cooldown(remain)) }
                }
                delay(COOLDOWN_TICK_MS)
            }
        }
    }

    companion object {
        private const val TAG = "ParentLockViewModel"
        private const val MAX_INPUT_LENGTH = 3
        private const val COOLDOWN_TICK_MS = 250L
    }
}
