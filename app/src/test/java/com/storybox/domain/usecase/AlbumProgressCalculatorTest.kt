package com.storybox.domain.usecase

import com.storybox.domain.model.AlbumProgressRow
import com.storybox.domain.model.ContinueKind
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumProgressCalculatorTest {

    private fun row(
        totalCount: Int,
        unknownDurationCount: Int = 0,
        completedCount: Int = 0,
        completedDurationMs: Long = 0L,
        totalDurationMs: Long = 0L
    ) = AlbumProgressRow(
        albumId = 1L,
        totalCount = totalCount,
        unknownDurationCount = unknownDurationCount,
        completedCount = completedCount,
        completedDurationMs = completedDurationMs,
        totalDurationMs = totalDurationMs
    )

    private fun track(
        id: Long,
        albumId: Long? = 1L,
        title: String = "第${id}集",
        durationMs: Long? = 10_000L,
        sortIndex: Int = id.toInt()
    ) = Track(
        id = id,
        albumId = albumId,
        title = title,
        fileUri = "content://story/track/$id",
        fileName = "$title.mp3",
        durationMs = durationMs,
        sortIndex = sortIndex
    )

    private fun record(
        trackId: Long,
        positionMs: Long = 0L,
        durationMs: Long = 10_000L,
        completed: Boolean = false,
        updatedAt: Long = 1L
    ) = PlayRecord(
        trackId = trackId,
        positionMs = positionMs,
        durationMs = durationMs,
        isCompleted = completed,
        updatedAt = updatedAt
    )

    @Test
    fun computePercent_allDurationsKnown_usesDurationWeighting() {
        val percent = AlbumProgressCalculator.computePercent(
            row(totalCount = 4, completedCount = 1, completedDurationMs = 25_000, totalDurationMs = 100_000)
        )
        assertEquals(25, percent)
    }

    @Test
    fun computePercent_someUnknownDurations_fallsBackToCount() {
        val percent = AlbumProgressCalculator.computePercent(
            row(
                totalCount = 4,
                unknownDurationCount = 1,
                completedCount = 2,
                completedDurationMs = 5_000,
                totalDurationMs = 90_000
            )
        )
        assertEquals(50, percent)
    }

    @Test
    fun computePercent_zeroTracks_returnsZero() {
        assertEquals(0, AlbumProgressCalculator.computePercent(row(totalCount = 0)))
    }

    @Test
    fun computePercent_allCompleted_returnsHundred() {
        val percent = AlbumProgressCalculator.computePercent(
            row(totalCount = 3, completedCount = 3, completedDurationMs = 60_000, totalDurationMs = 60_000)
        )
        assertEquals(100, percent)
    }

    @Test
    fun computePercent_overHundred_isClamped() {
        val percent = AlbumProgressCalculator.computePercent(
            row(totalCount = 2, completedCount = 2, completedDurationMs = 150_000, totalDurationMs = 100_000)
        )
        assertEquals(100, percent)
    }

    @Test
    fun computePercent_roundsToNearestInt() {
        assertEquals(
            33,
            AlbumProgressCalculator.computePercent(row(totalCount = 3, completedCount = 1))
        )
        assertEquals(
            67,
            AlbumProgressCalculator.computePercent(row(totalCount = 3, completedCount = 2))
        )
    }

    @Test
    fun computePercent_unknownCountZeroButZeroTotal_fallsBackToCount() {
        val percent = AlbumProgressCalculator.computePercent(
            row(totalCount = 2, completedCount = 1, totalDurationMs = 0)
        )
        assertEquals(50, percent)
    }

    @Test
    fun build_ignoresTracksOfOtherAlbums() {
        val progress = AlbumProgressCalculator.build(
            albumId = 1L,
            tracks = listOf(track(1, albumId = 1), track(2, albumId = 2), track(3, albumId = 1)),
            records = emptyList()
        )
        assertEquals(2, progress.totalCount)
        assertEquals(0, progress.percent)
        assertFalse(progress.hasContinue)
        assertEquals(ContinueKind.NONE, AlbumProgressCalculator.continueLabel(progress).kind)
    }

    @Test
    fun build_weightedPercentByCompletedDurations() {
        val tracks = listOf(
            track(1, durationMs = 10_000L),
            track(2, durationMs = 30_000L)
        )
        val records = listOf(record(trackId = 1, completed = true, updatedAt = 5))
        val progress = AlbumProgressCalculator.build(1L, tracks, records)
        assertEquals(25, progress.percent)
        assertEquals(1, progress.completedCount)
        assertFalse(progress.finished)
    }

    @Test
    fun build_partialRecord_returnsContinueWithIndexAndPosition() {
        val tracks = listOf(
            track(1, sortIndex = 0),
            track(2, sortIndex = 1),
            track(3, sortIndex = 2)
        )
        val records = listOf(
            record(trackId = 2, positionMs = 12_000L, durationMs = 60_000L, completed = false, updatedAt = 5)
        )
        val progress = AlbumProgressCalculator.build(1L, tracks, records)
        assertEquals(2L, progress.lastTrackId)
        assertEquals(2, progress.lastTrackIndex)
        val label = AlbumProgressCalculator.continueLabel(progress)
        assertEquals(ContinueKind.CONTINUE, label.kind)
        assertEquals(2, label.trackIndex)
        assertEquals(12_000L, label.positionMs)
    }

    @Test
    fun build_allCompleted_returnsFinishedLabel() {
        val tracks = listOf(track(1), track(2))
        val records = listOf(
            record(trackId = 1, completed = true, updatedAt = 1),
            record(trackId = 2, completed = true, updatedAt = 2)
        )
        val progress = AlbumProgressCalculator.build(1L, tracks, records)
        assertTrue(progress.finished)
        assertEquals(100, progress.percent)
        val label = AlbumProgressCalculator.continueLabel(progress)
        assertEquals(ContinueKind.FINISHED, label.kind)
        assertEquals(2, label.trackIndex)
    }

    @Test
    fun build_lastRecordCompletedButAlbumUnfinished_startsAtPositionZero() {
        val tracks = listOf(track(1), track(2), track(3))
        val records = listOf(
            record(trackId = 1, completed = true, updatedAt = 1),
            record(trackId = 2, completed = true, updatedAt = 5)
        )
        val progress = AlbumProgressCalculator.build(1L, tracks, records)
        assertFalse(progress.finished)
        val label = AlbumProgressCalculator.continueLabel(progress)
        assertEquals(ContinueKind.CONTINUE, label.kind)
        assertEquals(2, label.trackIndex)
        assertEquals(0L, label.positionMs)
    }

    @Test
    fun build_tracksOrderedBySortIndexNotInputOrder() {
        val tracks = listOf(
            track(10, title = "第三", sortIndex = 2),
            track(11, title = "第一", sortIndex = 0),
            track(12, title = "第二", sortIndex = 1)
        )
        val records = listOf(record(trackId = 12, positionMs = 3_000L, updatedAt = 7))
        val progress = AlbumProgressCalculator.build(1L, tracks, records)
        assertEquals(12L, progress.lastTrackId)
        assertEquals("第二", progress.lastTrackTitle)
        assertEquals(2, progress.lastTrackIndex)
    }

    @Test
    fun build_emptyAlbum_hasNoContinue() {
        val progress = AlbumProgressCalculator.build(1L, emptyList(), emptyList())
        assertFalse(progress.hasContinue)
        assertFalse(progress.finished)
        assertEquals(0, progress.percent)
        val label = AlbumProgressCalculator.continueLabel(progress)
        assertEquals(ContinueKind.NONE, label.kind)
        assertEquals(null, label.trackIndex)
    }
}
