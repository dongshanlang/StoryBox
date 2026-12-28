package com.storybox.data.repository

import com.storybox.core.log.AppLog
import com.storybox.core.time.TimeSource
import com.storybox.data.db.StoryBoxDatabase
import com.storybox.data.db.entity.PlayRecordEntity
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.repository.PlayRecordRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PlayRecordRepositoryImpl(
    private val db: StoryBoxDatabase,
    private val clock: TimeSource
) : PlayRecordRepository {
    private val dao = db.playRecordDao()

    override fun observeAll(): Flow<List<PlayRecord>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeByAlbum(albumId: Long): Flow<List<PlayRecord>> =
        dao.observeByAlbum(albumId).map { list -> list.map { it.toDomain() } }

    override fun observeLatestGlobal(): Flow<PlayRecord?> =
        dao.observeLatestGlobal().map { it?.toDomain() }

    override suspend fun getByTrack(trackId: Long): PlayRecord? =
        dao.getByTrack(trackId)?.toDomain()

    override suspend fun getByAlbumOnce(albumId: Long): List<PlayRecord> =
        dao.getByAlbumOnce(albumId).map { it.toDomain() }

    override suspend fun save(
        trackId: Long,
        positionMs: Long,
        durationMs: Long,
        isCompleted: Boolean
    ) {
        try {
            val existing = dao.getByTrack(trackId)
            dao.upsert(
                PlayRecordEntity(
                    id = existing?.id ?: 0,
                    trackId = trackId,
                    positionMs = if (isCompleted) 0 else positionMs,
                    durationMs = durationMs,
                    isCompleted = isCompleted,
                    updatedAt = clock.now()
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            AppLog.e("PlayRecordRepository", "save failed for trackId=$trackId", t)
        }
    }

    override suspend fun deleteByTrack(trackId: Long) = dao.deleteByTrack(trackId)
}
