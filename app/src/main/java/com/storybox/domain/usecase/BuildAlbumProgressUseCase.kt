package com.storybox.domain.usecase

import com.storybox.domain.model.AlbumProgress
import com.storybox.domain.repository.PlayRecordRepository
import com.storybox.domain.repository.TrackRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class BuildAlbumProgressUseCase(
    private val trackRepository: TrackRepository,
    private val playRecordRepository: PlayRecordRepository
) {
    fun observe(albumId: Long): Flow<AlbumProgress> = combine(
        trackRepository.observeByAlbum(albumId),
        playRecordRepository.observeByAlbum(albumId)
    ) { tracks, records ->
        AlbumProgressCalculator.build(albumId, tracks, records)
    }

    suspend fun build(albumId: Long): AlbumProgress {
        val tracks = trackRepository.getByAlbumOnce(albumId)
        val records = playRecordRepository.getByAlbumOnce(albumId)
        return AlbumProgressCalculator.build(albumId, tracks, records)
    }
}
