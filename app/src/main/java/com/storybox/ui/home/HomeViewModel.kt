package com.storybox.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storybox.AppContainer
import com.storybox.core.log.AppLog
import com.storybox.domain.model.Album
import com.storybox.domain.model.ContinueKind
import com.storybox.domain.model.ContinueLabel
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.model.Track
import com.storybox.domain.usecase.AlbumProgressCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AlbumCardUi(
    val albumId: Long,
    val name: String,
    val coverUri: String?,
    val ageRange: String,
    val trackCount: Int,
    val percent: Int,
    val finished: Boolean,
    val continueLabel: ContinueLabel
)

data class GlobalContinueUi(
    val albumId: Long,
    val albumName: String,
    val coverUri: String?,
    val trackId: Long,
    val trackTitle: String,
    val label: ContinueLabel
)

data class HomeUiState(
    val loading: Boolean = true,
    val albums: List<AlbumCardUi> = emptyList(),
    val globalContinue: GlobalContinueUi? = null,
    val error: Boolean = false
)

sealed interface HomeEvent {
    data class OpenAlbum(val albumId: Long) : HomeEvent
    data class OpenAlbumEdit(val albumId: Long) : HomeEvent
    data object OpenImport : HomeEvent
    data object OpenSettings : HomeEvent
    data object PlayGlobalContinue : HomeEvent
    data object Retry : HomeEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    val state: StateFlow<HomeUiState> = retryTrigger
        .flatMapLatest {
            combine(
                container.albumRepository.observeAll(),
                container.trackRepository.observeAll(),
                container.playRecordRepository.observeAll()
            ) { albums, tracks, records ->
                buildState(albums, tracks, records)
            }
                .catch { e ->
                    if (e is CancellationException) throw e
                    AppLog.e(TAG, "observe home data failed", e)
                    emit(HomeUiState(loading = false, error = true))
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeUiState())

    fun onEvent(event: HomeEvent) {
        when (event) {
            HomeEvent.Retry -> retryTrigger.update { it + 1 }
            HomeEvent.PlayGlobalContinue -> {
                val target = state.value.globalContinue ?: return
                viewModelScope.launch {
                    container.playbackConnection.playAlbum(
                        albumId = target.albumId,
                        startTrackId = target.trackId,
                        positionMs = target.label.positionMs
                    )
                }
            }
            is HomeEvent.OpenAlbum,
            is HomeEvent.OpenAlbumEdit,
            HomeEvent.OpenImport,
            HomeEvent.OpenSettings -> Unit // 导航/家长锁由 Route 处理
        }
    }

    private fun buildState(
        albums: List<Album>,
        tracks: List<Track>,
        records: List<PlayRecord>
    ): HomeUiState {
        val recordsByTrack = records.associateBy { it.trackId }
        val tracksByAlbum = tracks.filter { it.albumId != null }.groupBy { it.albumId!! }

        val cards = albums.map { album ->
            val albumTracks = tracksByAlbum[album.id].orEmpty()
                .sortedWith(compareBy<Track> { it.sortIndex }.thenBy { it.id })
            val albumRecords = albumTracks.mapNotNull { recordsByTrack[it.id] }
            val progress = AlbumProgressCalculator.build(album.id, albumTracks, albumRecords)
            AlbumCardUi(
                albumId = album.id,
                name = album.name,
                coverUri = album.coverUri,
                ageRange = album.ageRange,
                trackCount = albumTracks.size,
                percent = progress.percent,
                finished = progress.finished,
                continueLabel = AlbumProgressCalculator.continueLabel(progress)
            )
        }

        val latestRecord = records.maxByOrNull { it.updatedAt }
        val globalContinue = latestRecord?.let { record ->
            val track = tracks.firstOrNull { it.id == record.trackId }
            val album = track?.albumId?.let { albumId -> albums.firstOrNull { it.id == albumId } }
            if (track == null || album == null) {
                null
            } else {
                val albumTracks = tracksByAlbum[album.id].orEmpty()
                    .sortedWith(compareBy<Track> { it.sortIndex }.thenBy { it.id })
                val albumRecords = albumTracks.mapNotNull { recordsByTrack[it.id] }
                val progress = AlbumProgressCalculator.build(album.id, albumTracks, albumRecords)
                val label = AlbumProgressCalculator.continueLabel(progress)
                if (label.kind == ContinueKind.CONTINUE) {
                    GlobalContinueUi(
                        albumId = album.id,
                        albumName = album.name,
                        coverUri = album.coverUri,
                        trackId = track.id,
                        trackTitle = track.title,
                        label = label
                    )
                } else {
                    null
                }
            }
        }

        return HomeUiState(
            loading = false,
            albums = cards,
            globalContinue = globalContinue,
            error = false
        )
    }

    companion object {
        private const val TAG = "HomeViewModel"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
