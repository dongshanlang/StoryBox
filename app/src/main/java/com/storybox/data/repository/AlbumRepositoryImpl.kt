package com.storybox.data.repository

import androidx.room.withTransaction
import com.storybox.core.time.TimeSource
import com.storybox.data.db.StoryBoxDatabase
import com.storybox.domain.model.Album
import com.storybox.domain.model.Track
import com.storybox.domain.repository.AlbumRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AlbumRepositoryImpl(
    private val db: StoryBoxDatabase,
    private val clock: TimeSource
) : AlbumRepository {
    private val albumDao = db.albumDao()
    private val trackDao = db.trackDao()

    override fun observeAll(): Flow<List<Album>> =
        albumDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeById(id: Long): Flow<Album?> =
        albumDao.observeById(id).map { it?.toDomain() }

    override suspend fun getById(id: Long): Album? = albumDao.getById(id)?.toDomain()

    override suspend fun findByName(name: String): Album? = albumDao.findByName(name)?.toDomain()

    override suspend fun create(album: Album): Long {
        val now = clock.now()
        return albumDao.insert(
            album.copy(
                id = 0,
                createdAt = if (album.createdAt == 0L) now else album.createdAt,
                updatedAt = now
            ).toEntity()
        )
    }

    override suspend fun update(album: Album) {
        val existing = albumDao.getById(album.id) ?: return
        albumDao.update(
            existing.copy(
                name = album.name,
                coverUri = album.coverUri,
                description = album.description,
                ageRange = album.ageRange,
                tags = album.tags,
                updatedAt = clock.now()
            )
        )
    }

    override suspend fun updateCover(albumId: Long, coverUri: String?) {
        albumDao.updateCover(albumId, coverUri, clock.now())
    }

    override suspend fun deleteAlbum(albumId: Long, deleteTracks: Boolean): List<Track> {
        return db.withTransaction {
            val tracks = trackDao.getByAlbumOnce(albumId).map { it.toDomain() }
            if (deleteTracks) {
                trackDao.deleteByAlbum(albumId)
            }
            albumDao.deleteById(albumId)
            if (deleteTracks) tracks else emptyList()
        }
    }
}
