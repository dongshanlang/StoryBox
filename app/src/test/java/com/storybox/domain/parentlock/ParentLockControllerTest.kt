package com.storybox.domain.parentlock

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentLockControllerTest {

    @Test
    fun question_operandsAreWithinTenthToFortyNinth() {
        val controller = ParentLockController(random = Random(1))
        repeat(50) {
            val question = controller.currentQuestion()
            assertTrue(question.a in 10..49)
            assertTrue(question.b in 10..49)
            assertEquals(question.a + question.b, question.answer)
            controller.discardQuestion()
        }
    }

    @Test
    fun currentQuestion_isStableUntilDiscardedOrAnswered() {
        val controller = ParentLockController(random = Random(2))
        val first = controller.currentQuestion()
        val second = controller.currentQuestion()
        assertEquals(first, second)
    }

    @Test
    fun correctAnswer_returnsCorrectAndResetsAttempts() {
        val controller = ParentLockController(random = Random(3))
        val q1 = controller.currentQuestion()
        assertEquals(ParentLockCheck.Correct, controller.submit(q1.answer.toString(), nowMs = 0L))
        // 答对后重新出题
        val q2 = controller.currentQuestion()
        assertEquals(ParentLockCheck.Correct, controller.submit(" ${q2.answer} ", nowMs = 0L))
    }

    @Test
    fun wrongAnswers_threeTimes_entersThirtySecondCooldown() {
        val controller = ParentLockController(random = Random(4))
        repeat(2) { index ->
            val q = controller.currentQuestion()
            val result = controller.submit((q.answer + 1).toString(), nowMs = 1_000L)
            assertEquals(ParentLockCheck.Wrong(remainingAttempts = 2 - index), result)
        }
        val q = controller.currentQuestion()
        val third = controller.submit((q.answer + 1).toString(), nowMs = 5_000L)
        assertEquals(ParentLockCheck.Cooldown(30_000L), third)
        assertEquals(30_000L, controller.cooldownRemaining(5_000L))
        assertEquals(20_000L, controller.cooldownRemaining(15_000L))
        assertEquals(0L, controller.cooldownRemaining(35_000L))
    }

    @Test
    fun duringCooldown_evenCorrectAnswerIsRejected() {
        val controller = ParentLockController(random = Random(5))
        val q = controller.currentQuestion()
        repeat(3) {
            controller.submit("0", nowMs = 0L)
        }
        val result = controller.submit(q.answer.toString(), nowMs = 10_000L)
        assertEquals(ParentLockCheck.Cooldown(20_000L), result)
    }

    @Test
    fun afterCooldownExpires_stateResetsAndNewQuestionAccepted() {
        val controller = ParentLockController(random = Random(6))
        repeat(3) { controller.submit("0", nowMs = 0L) }
        assertEquals(ParentLockCheck.Cooldown(1L), controller.submit("0", nowMs = 29_999L))
        // 冷却结束后失败计数已清零：错一次只剩 2 次机会
        assertEquals(ParentLockCheck.Wrong(2), controller.submit("0", nowMs = 30_000L))
        val after = controller.currentQuestion()
        assertEquals(ParentLockCheck.Correct, controller.submit(after.answer.toString(), nowMs = 30_000L))
    }

    @Test
    fun nonNumericInput_countsAsWrongAttempt() {
        val controller = ParentLockController(random = Random(7))
        val result = controller.submit("abc", nowMs = 0L)
        assertEquals(ParentLockCheck.Wrong(remainingAttempts = 2), result)
    }

    @Test
    fun discardQuestion_keepsFailedAttemptCount() {
        val controller = ParentLockController(random = Random(8))
        controller.submit("0", nowMs = 0L)
        controller.submit("0", nowMs = 0L)
        controller.discardQuestion()
        val q = controller.currentQuestion()
        val result = controller.submit((q.answer + 1).toString(), nowMs = 0L)
        assertEquals(ParentLockCheck.Cooldown(30_000L), result)
    }

    @Test
    fun resetCooldownIfElapsed_doesNothingBeforeEnd() {
        val controller = ParentLockController(random = Random(9))
        repeat(3) { controller.submit("0", nowMs = 1_000L) }
        controller.resetCooldownIfElapsed(nowMs = 20_000L)
        assertEquals(11_000L, controller.cooldownRemaining(nowMs = 20_000L))
    }

    @Test
    fun resetCooldownIfElapsed_resetsAtDeadline() {
        val controller = ParentLockController(random = Random(10))
        repeat(3) { controller.submit("0", nowMs = 1_000L) }
        controller.resetCooldownIfElapsed(nowMs = 31_000L)
        assertEquals(0L, controller.cooldownRemaining(nowMs = 31_000L))
        val q = controller.currentQuestion()
        assertEquals(ParentLockCheck.Correct, controller.submit(q.answer.toString(), nowMs = 31_000L))
    }

    @Test
    fun customConfiguration_isRespected() {
        val controller = ParentLockController(
            random = Random(11),
            cooldownMs = 5_000L,
            maxAttempts = 1
        )
        assertEquals(ParentLockCheck.Cooldown(5_000L), controller.submit("0", nowMs = 100L))
        assertNotEquals(0L, controller.cooldownRemaining(nowMs = 100L))
    }
}
