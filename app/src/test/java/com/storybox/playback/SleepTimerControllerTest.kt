package com.storybox.playback

import com.storybox.core.time.FixedTimeSource
import com.storybox.testing.FakeSettingRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerControllerTest {

    private class Harness(
        startMs: Long = 1_000_000L,
        val settings: FakeSettingRepository = FakeSettingRepository()
    ) {
        val clock = FixedTimeSource(startMs)
        var expireCount = 0
        var finishedCount = 0
        var pauseAtEnd = false
        var lastState: SleepTimerState? = null

        fun controller(scope: kotlinx.coroutines.CoroutineScope): SleepTimerController =
            SleepTimerController(
                scope = scope,
                settingRepository = settings,
                clock = clock,
                onExpire = { expireCount++ },
                onPauseAtEndChanged = { pauseAtEnd = it },
                onStateChanged = { lastState = it },
                onFinished = { finishedCount++ }
            )
    }

    @Test
    fun startCountdown_persistsDeadlineAndTicksRemaining() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.MIN15)
        runCurrent()

        assertEquals(h.clock.current + 15 * 60_000L, h.settings.current.sleepTimerDeadline)
        assertEquals(SleepTimerState.Countdown(15 * 60_000L, SleepTimerOption.MIN15), h.lastState)
        assertFalse(h.pauseAtEnd)

        h.clock.current += 60_000L
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(SleepTimerState.Countdown(14 * 60_000L, SleepTimerOption.MIN15), h.lastState)
        assertEquals(0, h.expireCount)
        controller.stop()
    }

    @Test
    fun countdownExpiry_pausesViaCallbackClearsDeadlineAndSignalsFinished() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.MIN15)
        runCurrent()

        h.clock.current += 15 * 60_000L
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(1, h.expireCount)
        assertEquals(1, h.finishedCount)
        assertEquals(SleepTimerState.Off, h.lastState)
        assertNull(h.settings.current.sleepTimerDeadline)
        assertFalse(h.pauseAtEnd)
    }

    @Test
    fun clear_cancelsCountdownAndResetsPersistedState() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.MIN30)
        runCurrent()

        controller.clear()
        runCurrent()
        assertEquals(SleepTimerState.Off, h.lastState)
        assertNull(h.settings.current.sleepTimerDeadline)

        h.clock.current += 60 * 60_000L
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(0, h.expireCount)
        assertEquals(0, h.finishedCount)
    }

    @Test
    fun startingOff_clearsPreviousTimer() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.MIN60)
        runCurrent()
        controller.start(SleepTimerOption.OFF)
        runCurrent()
        assertEquals(SleepTimerState.Off, h.lastState)
        assertNull(h.settings.current.sleepTimerDeadline)
        assertEquals(0, h.expireCount)
    }

    @Test
    fun trackEnd_setsPauseAtEndAndPersistsZeroDeadline() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.TRACK_END)
        runCurrent()

        assertEquals(0L, h.settings.current.sleepTimerDeadline)
        assertTrue(h.pauseAtEnd)
        assertEquals(SleepTimerState.TrackEnd(null), h.lastState)
        assertEquals(0, h.expireCount)
    }

    @Test
    fun handleTrackEndReached_clearsStateAndSignalsFinished() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.TRACK_END)
        runCurrent()

        controller.handleTrackEndReached()
        assertEquals(SleepTimerState.Off, h.lastState)
        assertNull(h.settings.current.sleepTimerDeadline)
        assertFalse(h.pauseAtEnd)
        assertEquals(1, h.finishedCount)
        assertEquals(0, h.expireCount)
    }

    @Test
    fun startingCountdownAfterTrackEnd_disablesPauseAtEnd() = runTest {
        val h = Harness()
        val controller = h.controller(backgroundScope)
        controller.start(SleepTimerOption.TRACK_END)
        runCurrent()
        controller.start(SleepTimerOption.MIN15)
        runCurrent()
        assertFalse(h.pauseAtEnd)
        assertEquals(h.clock.current + 15 * 60_000L, h.settings.current.sleepTimerDeadline)
    }

    @Test
    fun restore_remainingTimeResumesCountdownWithMatchingOption() = runTest {
        val h = Harness(startMs = 1_000_000L)
        h.settings.updateSleepTimerDeadline(h.clock.current + 20 * 60_000L)
        val controller = h.controller(backgroundScope)

        controller.restore()
        runCurrent()

        assertEquals(SleepTimerState.Countdown(20 * 60_000L, SleepTimerOption.MIN30), h.lastState)
        assertFalse(h.pauseAtEnd)
        assertEquals(h.clock.current + 20 * 60_000L, h.settings.current.sleepTimerDeadline)

        h.clock.current += 20 * 60_000L
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1, h.expireCount)
        assertNull(h.settings.current.sleepTimerDeadline)
    }

    @Test
    fun restore_expiredDeadline_clearsWithoutExpiring() = runTest {
        val h = Harness(startMs = 1_000_000L)
        h.settings.updateSleepTimerDeadline(h.clock.current - 1L)
        val controller = h.controller(backgroundScope)

        controller.restore()
        runCurrent()

        assertEquals(SleepTimerState.Off, h.lastState)
        assertNull(h.settings.current.sleepTimerDeadline)
        assertFalse(h.pauseAtEnd)
        assertEquals(0, h.expireCount)
        assertEquals(0, h.finishedCount)
    }

    @Test
    fun restore_trackEndDeadline_restoresPauseAtEnd() = runTest {
        val h = Harness()
        h.settings.updateSleepTimerDeadline(0L)
        val controller = h.controller(backgroundScope)

        controller.restore()
        runCurrent()

        assertEquals(SleepTimerState.TrackEnd(null), h.lastState)
        assertTrue(h.pauseAtEnd)
    }

    @Test
    fun restore_noDeadline_resetsToOff() = runTest {
        val h = Harness()
        h.pauseAtEnd = true
        val controller = h.controller(backgroundScope)

        controller.restore()
        runCurrent()

        assertEquals(SleepTimerState.Off, h.lastState)
        assertFalse(h.pauseAtEnd)
    }

    @Test
    fun optionForRemaining_usesSmallestCoveringOption() {
        assertEquals(SleepTimerOption.MIN15, SleepTimerController.optionForRemaining(1L))
        assertEquals(SleepTimerOption.MIN15, SleepTimerController.optionForRemaining(15 * 60_000L))
        assertEquals(SleepTimerOption.MIN30, SleepTimerController.optionForRemaining(15 * 60_000L + 1L))
        assertEquals(SleepTimerOption.MIN30, SleepTimerController.optionForRemaining(30 * 60_000L))
        assertEquals(SleepTimerOption.MIN45, SleepTimerController.optionForRemaining(30 * 60_000L + 1L))
        assertEquals(SleepTimerOption.MIN60, SleepTimerController.optionForRemaining(45 * 60_000L + 1L))
        assertEquals(SleepTimerOption.MIN60, SleepTimerController.optionForRemaining(60 * 60_000L))
    }

    @Test
    fun sleepTimerOptionFromPersist_mapsKnownValuesAndDefaultsToOff() {
        assertEquals(SleepTimerOption.OFF, SleepTimerOption.fromPersist(null))
        assertEquals(SleepTimerOption.OFF, SleepTimerOption.fromPersist("garbage"))
        assertEquals(SleepTimerOption.MIN15, SleepTimerOption.fromPersist("15"))
        assertEquals(SleepTimerOption.MIN60, SleepTimerOption.fromPersist("60"))
        assertEquals(SleepTimerOption.TRACK_END, SleepTimerOption.fromPersist("TRACK_END"))
    }
}
