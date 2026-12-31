package com.storybox.domain.repository

import com.storybox.domain.model.Album
import com.storybox.domain.model.AppSetting
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.model.Track
import kotlinx.coroutines.flow.Flow

interface AlbumRepository {
    fun observeAll(): Flow<List<Album>>
    fun observeById(id: Long): Flow<Album?>
    suspend fun getById(id: Long): Album?
    suspend fun findByName(name: String): Album?
    suspend fun create(album: Album): Long
    suspend fun update(album: Album)
    suspend fun updateCover(albumId: Long, coverUri: String?)
    suspend fun deleteAlbum(albumId: Long, deleteTracks: Boolean): List<Track>
}

interface TrackRepository {
    fun observeAll(): Flow<List<Track>>
    fun observeByAlbum(albumId: Long): Flow<List<Track>>
    fun observeUnassigned(): Flow<List<Track>>
    suspend fun getByAlbumOnce(albumId: Long): List<Track>
    suspend fun getById(id: Long): Track?
    suspend fun getUnassignedOnce(): List<Track>
    suspend fun findByUri(albumId: Long, uri: String): Track?
    suspend fun insert(track: Track): Long
    suspend fun insertBatch(albumId: Long, tracks: List<Track>): List<Long>
    suspend fun update(track: Track)
    suspend fun rename(id: Long, title: String)
    suspend fun reorder(albumId: Long, orderedIds: List<Long>)
    suspend fun deleteById(id: Long)
    suspend fun assignToAlbum(trackId: Long, albumId: Long?): Boolean
}

interface PlayRecordRepository {
    fun observeAll(): Flow<List<PlayRecord>>
    fun observeByAlbum(albumId: Long): Flow<List<PlayRecord>>
    fun observeLatestGlobal(): Flow<PlayRecord?>
    suspend fun getByTrack(trackId: Long): PlayRecord?
    suspend fun getByAlbumOnce(albumId: Long): List<PlayRecord>
    suspend fun save(trackId: Long, positionMs: Long, durationMs: Long, isCompleted: Boolean)
    suspend fun deleteByTrack(trackId: Long)
}

interface SettingRepository {
    fun observe(): Flow<AppSetting?>
    suspend fun get(): AppSetting
    suspend fun initIfAbsent()
    suspend fun updateSpeed(speed: Float)
    suspend fun updateDefaultSleepTimer(option: String)
    suspend fun updateParentLockEnabled(enabled: Boolean)
    suspend fun updateSleepTimerDeadline(deadline: Long?)
}

interface SourceFileDeleter {
    suspend fun delete(uri: String): Boolean
}
