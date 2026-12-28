package com.storybox.data.repository

import androidx.room.withTransaction
import com.storybox.core.time.TimeSource
import com.storybox.data.db.StoryBoxDatabase
import com.storybox.domain.model.Track
import com.storybox.domain.repository.TrackRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TrackRepositoryImpl(
    private val db: StoryBoxDatabase,
    private val clock: TimeSource
) : TrackRepository {
    private val trackDao = db.trackDao()

    override fun observeAll(): Flow<List<Track>> =
        trackDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeByAlbum(albumId: Long): Flow<List<Track>> =
        trackDao.observeByAlbum(albumId).map { list -> list.map { it.toDomain() } }

    override fun observeUnassigned(): Flow<List<Track>> =
        trackDao.observeUnassigned().map { list -> list.map { it.toDomain() } }

    override suspend fun getByAlbumOnce(albumId: Long): List<Track> =
        trackDao.getByAlbumOnce(albumId).map { it.toDomain() }

    override suspend fun getById(id: Long): Track? = trackDao.getById(id)?.toDomain()

    override suspend fun getUnassignedOnce(): List<Track> =
        trackDao.getUnassignedOnce().map { it.toDomain() }

    override suspend fun findByUri(albumId: Long, uri: String): Track? =
        trackDao.findByUri(albumId, uri)?.toDomain()

    override suspend fun insert(track: Track): Long {
        val now = clock.now()
        return trackDao.insert(
            track.copy(
                createdAt = if (track.createdAt == 0L) now else track.createdAt,
                updatedAt = now
            ).toEntity()
        )
    }

    override suspend fun insertBatch(albumId: Long, tracks: List<Track>): List<Long> {
        if (tracks.isEmpty()) return emptyList()
        val now = clock.now()
        return db.withTransaction {
            val base = trackDao.maxSortIndex(albumId) + 1
            trackDao.insertAll(
                tracks.mapIndexed { index, track ->
                    track.copy(
                        albumId = albumId,
                        sortIndex = base + index,
                        createdAt = if (track.createdAt == 0L) now else track.createdAt,
                        updatedAt = now
                    ).toEntity()
                }
            )
        }
    }

    override suspend fun update(track: Track) {
        val existing = trackDao.getById(track.id) ?: return
        trackDao.update(
            existing.copy(
                albumId = track.albumId,
                title = track.title,
                durationMs = track.durationMs,
                sortIndex = track.sortIndex,
                updatedAt = clock.now()
            )
        )
    }

    override suspend fun rename(id: Long, title: String) {
        trackDao.rename(id, title, clock.now())
    }

    override suspend fun reorder(albumId: Long, orderedIds: List<Long>) {
        val now = clock.now()
        db.withTransaction {
            orderedIds.forEachIndexed { index, id ->
                trackDao.updateSortIndex(id, index, now)
            }
        }
    }

    override suspend fun deleteById(id: Long) {
        trackDao.deleteById(id)
    }

    override suspend fun assignToAlbum(trackId: Long, albumId: Long?): Boolean {
        val track = trackDao.getById(trackId) ?: return false
        if (albumId == null) {
            trackDao.assignToAlbum(trackId, null, 0, clock.now())
            return true
        }
        if (db.albumDao().getById(albumId) == null) return false
        val nextIndex = trackDao.maxSortIndex(albumId) + 1
        trackDao.assignToAlbum(trackId, albumId, nextIndex, clock.now())
        return true
    }
}
