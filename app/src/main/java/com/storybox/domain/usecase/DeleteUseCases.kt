package com.storybox.domain.usecase

import com.storybox.domain.repository.AlbumRepository
import com.storybox.domain.repository.SourceFileDeleter
import com.storybox.domain.repository.TrackRepository

data class DeleteOutcome(
    val removedTracks: Int = 0,
    val deletedSourceFiles: Int = 0,
    val failedSourceDeletes: Int = 0
)

/**
 * 删除专辑：
 * - deleteTracks=false：仅删专辑，单集由外键置为未归类（album_id NULL），播放记录保留，不触碰源文件；
 * - deleteTracks=true：同一事务内删除专辑与单集（播放记录级联删除）；
 * - deleteSourceFiles 仅在 deleteTracks=true 时生效，且在事务提交后逐个物理删除。
 */
class DeleteAlbumUseCase(
    private val albumRepository: AlbumRepository,
    private val sourceFileDeleter: SourceFileDeleter
) {
    suspend operator fun invoke(
        albumId: Long,
        deleteTracks: Boolean,
        deleteSourceFiles: Boolean
    ): DeleteOutcome {
        val removed = albumRepository.deleteAlbum(albumId, deleteTracks)
        if (!deleteTracks || !deleteSourceFiles) {
            return DeleteOutcome(removedTracks = removed.size)
        }
        var deleted = 0
        var failed = 0
        removed.forEach { track ->
            if (sourceFileDeleter.delete(track.fileUri)) deleted++ else failed++
        }
        return DeleteOutcome(
            removedTracks = removed.size,
            deletedSourceFiles = deleted,
            failedSourceDeletes = failed
        )
    }
}

/**
 * 删除单集：默认仅删数据库条目（播放记录级联）；仅当 deleteSourceFile=true 时在事务之后物理删除源文件。
 */
class RemoveTrackUseCase(
    private val trackRepository: TrackRepository,
    private val sourceFileDeleter: SourceFileDeleter
) {
    suspend operator fun invoke(trackId: Long, deleteSourceFile: Boolean): DeleteOutcome {
        val track = trackRepository.getById(trackId) ?: return DeleteOutcome()
        trackRepository.deleteById(trackId)
        if (!deleteSourceFile) return DeleteOutcome(removedTracks = 1)
        val deleted = sourceFileDeleter.delete(track.fileUri)
        return DeleteOutcome(
            removedTracks = 1,
            deletedSourceFiles = if (deleted) 1 else 0,
            failedSourceDeletes = if (deleted) 0 else 1
        )
    }
}
