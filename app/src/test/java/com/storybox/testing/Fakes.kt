package com.storybox.testing

import com.storybox.domain.model.Album
import com.storybox.domain.model.AppSetting
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.model.Track
import com.storybox.domain.repository.AlbumRepository
import com.storybox.domain.repository.PlayRecordRepository
import com.storybox.domain.repository.SettingRepository
import com.storybox.domain.repository.SourceFileDeleter
import com.storybox.domain.repository.TrackRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

data class SavedRecord(
    val trackId: Long,
    val positionMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean
)

class FakePlayRecordRepository : PlayRecordRepository {
    val saved: MutableList<SavedRecord> = mutableListOf()

    override fun observeAll(): Flow<List<PlayRecord>> = flowOf(emptyList())
    override fun observeByAlbum(albumId: Long): Flow<List<PlayRecord>> = flowOf(emptyList())
    override fun observeLatestGlobal(): Flow<PlayRecord?> = flowOf(null)
    override suspend fun getByTrack(trackId: Long): PlayRecord? = null
    override suspend fun getByAlbumOnce(albumId: Long): List<PlayRecord> = emptyList()
    override suspend fun save(trackId: Long, positionMs: Long, durationMs: Long, isCompleted: Boolean) {
        saved += SavedRecord(trackId, positionMs, durationMs, isCompleted)
    }
    override suspend fun deleteByTrack(trackId: Long) = Unit
}

class FakeSettingRepository(initial: AppSetting = AppSetting()) : SettingRepository {
    private val state = MutableStateFlow<AppSetting?>(initial)

    val current: AppSetting get() = state.value ?: AppSetting()

    override fun observe(): Flow<AppSetting?> = state
    override suspend fun get(): AppSetting = state.value ?: AppSetting()
    override suspend fun initIfAbsent() {
        if (state.value == null) state.value = AppSetting()
    }
    override suspend fun updateSpeed(speed: Float) {
        state.value = current.copy(playbackSpeed = speed)
    }
    override suspend fun updateDefaultSleepTimer(option: String) {
        state.value = current.copy(defaultSleepTimer = option)
    }
    override suspend fun updateParentLockEnabled(enabled: Boolean) {
        state.value = current.copy(parentLockEnabled = enabled)
    }
    override suspend fun updateSleepTimerDeadline(deadline: Long?) {
        state.value = current.copy(sleepTimerDeadline = deadline)
    }
}

class FakeTrackRepository(initialTracks: List<Track> = emptyList()) : TrackRepository {
    val tracks: MutableList<Track> = initialTracks.toMutableList()
    val deletedIds: MutableList<Long> = mutableListOf()
    val renamed: MutableList<Pair<Long, String>> = mutableListOf()

    override fun observeAll(): Flow<List<Track>> = flowOf(tracks.toList())
    override fun observeByAlbum(albumId: Long): Flow<List<Track>> =
        flowOf(tracks.filter { it.albumId == albumId })
    override fun observeUnassigned(): Flow<List<Track>> = flowOf(tracks.filter { it.albumId == null })
    override suspend fun getByAlbumOnce(albumId: Long): List<Track> =
        tracks.filter { it.albumId == albumId }.sortedWith(compareBy({ it.sortIndex }, { it.id }))
    override suspend fun getById(id: Long): Track? = tracks.firstOrNull { it.id == id }
    override suspend fun getUnassignedOnce(): List<Track> = tracks.filter { it.albumId == null }
    override suspend fun findByUri(albumId: Long, uri: String): Track? =
        tracks.firstOrNull { it.albumId == albumId && it.fileUri == uri }
    override suspend fun insert(track: Track): Long {
        tracks += track
        return track.id
    }
    override suspend fun insertBatch(albumId: Long, tracks: List<Track>): List<Long> {
        this.tracks += tracks
        return tracks.map { it.id }
    }
    override suspend fun update(track: Track) {
        val index = tracks.indexOfFirst { it.id == track.id }
        if (index >= 0) tracks[index] = track
    }
    override suspend fun rename(id: Long, title: String) {
        renamed += id to title
        val index = tracks.indexOfFirst { it.id == id }
        if (index >= 0) tracks[index] = tracks[index].copy(title = title)
    }
    override suspend fun reorder(albumId: Long, orderedIds: List<Long>) = Unit
    override suspend fun deleteById(id: Long) {
        deletedIds += id
        tracks.removeAll { it.id == id }
    }
    override suspend fun assignToAlbum(trackId: Long, albumId: Long?): Boolean = true
}

class FakeAlbumRepository(
    private val tracksToRemove: List<Track> = emptyList()
) : AlbumRepository {
    var deleteAlbumCalls: Int = 0
    var lastDeleteTracksFlag: Boolean? = null

    override fun observeAll(): Flow<List<Album>> = flowOf(emptyList())
    override fun observeById(id: Long): Flow<Album?> = flowOf(null)
    override suspend fun getById(id: Long): Album? = null
    override suspend fun findByName(name: String): Album? = null
    override suspend fun create(album: Album): Long = 1L
    override suspend fun update(album: Album) = Unit
    override suspend fun updateCover(albumId: Long, coverUri: String?) = Unit
    override suspend fun deleteAlbum(albumId: Long, deleteTracks: Boolean): List<Track> {
        deleteAlbumCalls++
        lastDeleteTracksFlag = deleteTracks
        return if (deleteTracks) tracksToRemove else emptyList()
    }
}

class FakeSourceFileDeleter(
    private val results: Map<String, Boolean> = emptyMap()
) : SourceFileDeleter {
    val requested: MutableList<String> = mutableListOf()
    override suspend fun delete(uri: String): Boolean {
        requested += uri
        return results[uri] ?: true
    }
}
