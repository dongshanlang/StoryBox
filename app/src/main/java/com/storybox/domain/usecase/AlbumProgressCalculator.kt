package com.storybox.domain.usecase

import com.storybox.domain.model.AlbumProgress
import com.storybox.domain.model.AlbumProgressRow
import com.storybox.domain.model.ContinueKind
import com.storybox.domain.model.ContinueLabel
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.model.Track
import kotlin.math.roundToInt

/**
 * 专辑进度与续播入口的纯计算逻辑（无 Android 依赖，可纯 JVM 单测）。
 */
object AlbumProgressCalculator {

    fun computePercent(row: AlbumProgressRow): Int {
        if (row.totalCount == 0) return 0
        val byDuration = row.unknownDurationCount == 0 && row.totalDurationMs > 0
        val ratio = if (byDuration) {
            row.completedDurationMs.toDouble() / row.totalDurationMs
        } else {
            row.completedCount.toDouble() / row.totalCount
        }
        return (ratio * 100).roundToInt().coerceIn(0, 100)
    }

    fun build(albumId: Long, tracks: List<Track>, records: List<PlayRecord>): AlbumProgress {
        val albumTracks = tracks
            .filter { it.albumId == albumId }
            .sortedWith(compareBy<Track> { it.sortIndex }.thenBy { it.id })
        if (albumTracks.isEmpty()) {
            return AlbumProgress(albumId = albumId, totalCount = 0, completedCount = 0, percent = 0)
        }
        val recordByTrack = records.associateBy { it.trackId }
        var completedCount = 0
        var completedDurationMs = 0L
        var totalDurationMs = 0L
        var unknownDurationCount = 0
        albumTracks.forEach { track ->
            val record = recordByTrack[track.id]
            val duration = track.durationMs
            if (duration == null) {
                unknownDurationCount++
            } else {
                totalDurationMs += duration
            }
            if (record?.isCompleted == true) {
                completedCount++
                if (duration != null) completedDurationMs += duration
            }
        }
        val row = AlbumProgressRow(
            albumId = albumId,
            totalCount = albumTracks.size,
            unknownDurationCount = unknownDurationCount,
            completedCount = completedCount,
            completedDurationMs = completedDurationMs,
            totalDurationMs = totalDurationMs
        )
        var latestRecord: PlayRecord? = null
        var latestIndex: Int? = null
        albumTracks.forEachIndexed { index, track ->
            val record = recordByTrack[track.id]
            if (record != null && (latestRecord == null || record.updatedAt > latestRecord!!.updatedAt)) {
                latestRecord = record
                latestIndex = index
            }
        }
        val latestTrack = latestIndex?.let { albumTracks[it] }
        return AlbumProgress(
            albumId = albumId,
            totalCount = albumTracks.size,
            completedCount = completedCount,
            percent = computePercent(row),
            lastTrackId = latestTrack?.id,
            lastTrackTitle = latestTrack?.title,
            lastTrackIndex = latestIndex?.plus(1),
            lastPositionMs = latestRecord?.positionMs,
            lastDurationMs = latestRecord?.durationMs,
            lastPlayedAt = latestRecord?.updatedAt,
            lastCompleted = latestRecord?.isCompleted == true
        )
    }

    fun continueLabel(progress: AlbumProgress): ContinueLabel {
        if (progress.lastTrackId == null) return ContinueLabel(ContinueKind.NONE)
        if (progress.finished) {
            return ContinueLabel(ContinueKind.FINISHED, progress.lastTrackIndex, 0L)
        }
        val position = if (progress.lastCompleted) 0L else (progress.lastPositionMs ?: 0L)
        return ContinueLabel(ContinueKind.CONTINUE, progress.lastTrackIndex, position.coerceAtLeast(0L))
    }
}
