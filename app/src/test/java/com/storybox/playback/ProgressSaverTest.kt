package com.storybox.playback

import com.storybox.testing.FakePlayRecordRepository
import com.storybox.testing.SavedRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressSaverTest {

    @Test
    fun saveSnapshot_persistsAtLeastFiveSecondIntervalByDefault() {
        assertEquals(5_000L, ProgressSaver.DEFAULT_INTERVAL_MS)
    }

    @Test
    fun loop_savesOnlyEveryInterval() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = backgroundScope)
        var position = 1_000L
        saver.start { ProgressSnapshot(trackId = 1L, positionMs = position, durationMs = 60_000L) }

        advanceTimeBy(4_999L)
        runCurrent()
        assertTrue(repository.saved.isEmpty())

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, repository.saved.size)
        assertEquals(SavedRecord(1L, 1_000L, 60_000L, false), repository.saved[0])

        position = 7_500L
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(2, repository.saved.size)
        assertEquals(7_500L, repository.saved[1].positionMs)
        saver.stop()
    }

    @Test
    fun sameTrackSmallPositionChange_isDeduplicated() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 10_000L, durationMs = 60_000L))
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 10_400L, durationMs = 60_000L))
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 9_500L, durationMs = 60_000L))
        assertEquals(1, repository.saved.size)
    }

    @Test
    fun sameTrackPositionChangeAtLeastOneSecond_isSaved() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 10_000L, durationMs = 60_000L))
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 11_000L, durationMs = 60_000L))
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 9_000L, durationMs = 60_000L))
        assertEquals(3, repository.saved.size)
        assertEquals(listOf(10_000L, 11_000L, 9_000L), repository.saved.map { it.positionMs })
    }

    @Test
    fun switchingTrack_alwaysSavesEvenAtSamePosition() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 5_000L, durationMs = 60_000L))
        saver.saveSnapshot(ProgressSnapshot(2L, positionMs = 5_000L, durationMs = 60_000L))
        assertEquals(2, repository.saved.size)
        assertEquals(2L, repository.saved[1].trackId)
    }

    @Test
    fun reachingNinetyFivePercent_marksCompletedAndZeroesPosition() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 94_999L, durationMs = 100_000L))
        assertFalse(repository.saved.last().isCompleted)
        assertEquals(94_999L, repository.saved.last().positionMs)

        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 95_000L, durationMs = 100_000L))
        assertEquals(2, repository.saved.size)
        assertEquals(0L, repository.saved[1].positionMs)
        assertTrue(repository.saved[1].isCompleted)
        assertEquals(100_000L, repository.saved[1].durationMs)
    }

    @Test
    fun completionStateChange_isSavedEvenWhenPositionUnchanged() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 96_000L, durationMs = 100_000L))
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 97_000L, durationMs = 100_000L))
        assertEquals(1, repository.saved.size)
    }

    @Test
    fun unknownDuration_neverMarksCompleted() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = 120_000L, durationMs = 0L))
        assertEquals(1, repository.saved.size)
        assertFalse(repository.saved[0].isCompleted)
        assertEquals(120_000L, repository.saved[0].positionMs)
    }

    @Test
    fun negativeSnapshotValues_areClampedToZero() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveSnapshot(ProgressSnapshot(1L, positionMs = -500L, durationMs = -1L))
        assertEquals(SavedRecord(1L, 0L, 0L, false), repository.saved.single())
    }

    @Test
    fun saveNow_withNullSnapshot_doesNotSave() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        saver.saveNow { null }
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun saveNow_savesCurrentSnapshotEvenIfLoopStopped() = runTest {
        val repository = FakePlayRecordRepository()
        val saver = ProgressSaver(repository = repository, scope = this)
        var position = 2_000L
        saver.start { ProgressSnapshot(1L, positionMs = position, durationMs = 20_000L) }
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, repository.saved.size)

        saver.stop()
        position = 6_000L
        saver.saveNow { ProgressSnapshot(1L, positionMs = position, durationMs = 20_000L) }
        assertEquals(2, repository.saved.size)
        assertEquals(6_000L, repository.saved[1].positionMs)

        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(2, repository.saved.size)
    }
}
