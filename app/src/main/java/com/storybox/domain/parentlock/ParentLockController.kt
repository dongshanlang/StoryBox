package com.storybox.domain.parentlock

import kotlin.random.Random

data class ArithmeticQuestion(val a: Int, val b: Int) {
    val answer: Int get() = a + b
}

sealed interface ParentLockCheck {
    data object Correct : ParentLockCheck
    data class Wrong(val remainingAttempts: Int) : ParentLockCheck
    data class Cooldown(val remainMs: Long) : ParentLockCheck
}

/**
 * 家长锁算术题：随机 a+b（a、b ∈ 10..49），答案只在内存校验、不落库。
 * 连续答错 [maxAttempts] 次进入 [cooldownMs] 冷却；答对或冷却结束后重置连错计数。
 */
class ParentLockController(
    private val random: Random = Random.Default,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
) {
    private var question: ArithmeticQuestion? = null
    private var failedAttempts: Int = 0
    private var cooldownUntilMs: Long = 0L

    fun currentQuestion(): ArithmeticQuestion {
        return question ?: newQuestion().also { question = it }
    }

    fun cooldownRemaining(nowMs: Long): Long = (cooldownUntilMs - nowMs).coerceAtLeast(0L)

    fun submit(input: String, nowMs: Long): ParentLockCheck {
        val remainCooldown = cooldownRemaining(nowMs)
        if (remainCooldown > 0L) {
            return ParentLockCheck.Cooldown(remainCooldown)
        }
        if (cooldownUntilMs > 0L) {
            // 冷却刚结束，重置状态并重新出题
            cooldownUntilMs = 0L
            failedAttempts = 0
            question = null
        }
        val current = currentQuestion()
        val value = input.trim().toIntOrNull()
        if (value != null && value == current.answer) {
            failedAttempts = 0
            question = null
            return ParentLockCheck.Correct
        }
        failedAttempts++
        question = null
        if (failedAttempts >= maxAttempts) {
            failedAttempts = 0
            cooldownUntilMs = nowMs + cooldownMs
            return ParentLockCheck.Cooldown(cooldownMs)
        }
        return ParentLockCheck.Wrong(remainingAttempts = maxAttempts - failedAttempts)
    }

    /** 取消对话框时调用：清空当前题目，但保留连错计数与冷却状态。 */
    fun discardQuestion() {
        question = null
    }

    /**
     * 冷却时间已到时重置连错计数与当前题目；未到冷却结束时不做任何事。
     * 用于 UI 在冷却倒计时归零后重新出题，确保展示的题目与校验使用的是同一题。
     */
    fun resetCooldownIfElapsed(nowMs: Long) {
        if (cooldownUntilMs > 0L && nowMs >= cooldownUntilMs) {
            cooldownUntilMs = 0L
            failedAttempts = 0
            question = null
        }
    }

    private fun newQuestion(): ArithmeticQuestion {
        val a = random.nextInt(MIN_OPERAND, MAX_OPERAND + 1)
        val b = random.nextInt(MIN_OPERAND, MAX_OPERAND + 1)
        return ArithmeticQuestion(a, b)
    }

    companion object {
        const val MIN_OPERAND = 10
        const val MAX_OPERAND = 49
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_COOLDOWN_MS = 30_000L
    }
}
