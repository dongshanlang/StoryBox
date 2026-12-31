package com.storybox.ui.album

import android.net.Uri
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
import com.storybox.playback.PlaybackUiState
import com.storybox.ui.component.TrackRowUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ActionMenuUi(
    val trackId: Long,
    val title: String,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean
)

data class RenameDialogUi(
    val trackId: Long,
    val value: String,
    val error: Boolean = false
)

data class DeleteTrackDialogUi(
    val trackId: Long,
    val title: String,
    val deleteSource: Boolean = false
)

data class SourceConfirmUi(
    val trackId: Long,
    val title: String
)

sealed interface AlbumDetailMessage {
    data object TrackRemoved : AlbumDetailMessage
    data object TrackRemovedSourceOk : AlbumDetailMessage
    data class TrackRemovedSourceFailed(val count: Int) : AlbumDetailMessage
    data object TrackUnavailable : AlbumDetailMessage
}

data class AlbumDetailUiState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val albumId: Long = 0,
    val name: String = "",
    val coverUri: String? = null,
    val description: String = "",
    val ageRange: String = "",
    val tags: List<String> = emptyList(),
    val tracks: List<TrackRowUi> = emptyList(),
    val totalDurationMs: Long? = null,
    val percent: Int = 0,
    val continueLabel: ContinueLabel = ContinueLabel(ContinueKind.NONE),
    val actionMenu: ActionMenuUi? = null,
    val renameDialog: RenameDialogUi? = null,
    val deleteDialog: DeleteTrackDialogUi? = null,
    val sourceConfirm: SourceConfirmUi? = null,
    val message: AlbumDetailMessage? = null
)

sealed interface AlbumDetailEvent {
    data object Back : AlbumDetailEvent
    data object EditAlbum : AlbumDetailEvent
    data object PlayAllOrContinue : AlbumDetailEvent
    data class PlayTrack(val trackId: Long) : AlbumDetailEvent
    data class TrackLongPress(val trackId: Long) : AlbumDetailEvent
    data class ActionRename(val trackId: Long) : AlbumDetailEvent
    data class ActionMoveUp(val trackId: Long) : AlbumDetailEvent
    data class ActionMoveDown(val trackId: Long) : AlbumDetailEvent
    data class ActionRemoveFromAlbum(val trackId: Long) : AlbumDetailEvent
    data class ActionDelete(val trackId: Long) : AlbumDetailEvent
    data object ActionDismiss : AlbumDetailEvent
    data object RenameDismiss : AlbumDetailEvent
    data class RenameInputChange(val value: String) : AlbumDetailEvent
    data object RenameConfirm : AlbumDetailEvent
    data object DeleteDismiss : AlbumDetailEvent
    data class DeleteToggleSource(val checked: Boolean) : AlbumDetailEvent
    data object DeleteConfirm : AlbumDetailEvent
    data object SourceConfirmDismiss : AlbumDetailEvent
    data object SourceConfirmConfirm : AlbumDetailEvent
    data object MessageShown : AlbumDetailEvent
}

class AlbumDetailViewModel(
    private val albumId: Long,
    private val container: AppContainer
) : ViewModel() {

    private data class Content(
        val album: Album?,
        val tracks: List<Track>,
        val records: List<PlayRecord>,
        val availability: Map<Long, Boolean>
    )

    private data class Overlay(
        val actionMenu: ActionMenuUi? = null,
        val renameDialog: RenameDialogUi? = null,
        val deleteDialog: DeleteTrackDialogUi? = null,
        val sourceConfirm: SourceConfirmUi? = null,
        val message: AlbumDetailMessage? = null
    )

    private val overlay = MutableStateFlow(Overlay())

    private val contentFlow: Flow<Content> = combine(
        container.albumRepository.observeById(albumId),
        container.trackRepository.observeByAlbum(albumId),
        container.playRecordRepository.observeByAlbum(albumId)
    ) { album, tracks, records ->
        Content(album = album, tracks = tracks, records = records, availability = emptyMap())
    }

    /**
     * 源文件可读性独立成流：onStart 先发空表让首屏立即渲染，
     * 随后只读一次持久权限，按 tree 归属批量判断，避免逐条打开文件。
     */
    private val availabilityMap: Flow<Map<Long, Boolean>> =
        container.trackRepository.observeByAlbum(albumId)
            .map { tracks ->
                withContext(Dispatchers.IO) {
                    val roots = container.permissionChecker.readableRoots()
                    tracks.associate { track ->
                        val readable = try {
                            container.permissionChecker.isReadable(roots, Uri.parse(track.fileUri))
                        } catch (e: Exception) {
                            AppLog.w(TAG, "canRead failed for trackId=${track.id}", e)
                            false
                        }
                        track.id to readable
                    }
                }
            }
            .onStart { emit(emptyMap()) }

    val state: StateFlow<AlbumDetailUiState> = combine(
        contentFlow,
        availabilityMap,
        container.playbackConnection.state,
        overlay
    ) { content, availability, playback, overlayState ->
        buildUi(content.copy(availability = availability), playback, overlayState)
    }.catch { e ->
        if (e is CancellationException) throw e
        AppLog.e(TAG, "observe album detail failed for albumId=$albumId", e)
        emit(AlbumDetailUiState(loading = false, missing = true, albumId = albumId))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AlbumDetailUiState(albumId = albumId)
    )

    fun onEvent(event: AlbumDetailEvent) {
        when (event) {
            AlbumDetailEvent.Back,
            AlbumDetailEvent.EditAlbum -> Unit // 导航由 Route 处理
            AlbumDetailEvent.PlayAllOrContinue -> playAllOrContinue()
            is AlbumDetailEvent.PlayTrack -> playTrack(event.trackId)
            is AlbumDetailEvent.TrackLongPress -> showActionMenu(event.trackId)
            is AlbumDetailEvent.ActionRename -> openRenameDialog(event.trackId)
            is AlbumDetailEvent.ActionMoveUp -> moveTrack(event.trackId, -1)
            is AlbumDetailEvent.ActionMoveDown -> moveTrack(event.trackId, 1)
            is AlbumDetailEvent.ActionRemoveFromAlbum -> removeFromAlbum(event.trackId)
            is AlbumDetailEvent.ActionDelete -> openDeleteDialog(event.trackId)
            AlbumDetailEvent.ActionDismiss -> overlay.update { it.copy(actionMenu = null) }
            AlbumDetailEvent.RenameDismiss -> overlay.update { it.copy(renameDialog = null) }
            is AlbumDetailEvent.RenameInputChange -> overlay.update { current ->
                val dialog = current.renameDialog ?: return@update current
                current.copy(renameDialog = dialog.copy(value = event.value, error = false))
            }
            AlbumDetailEvent.RenameConfirm -> confirmRename()
            AlbumDetailEvent.DeleteDismiss -> overlay.update { it.copy(deleteDialog = null) }
            is AlbumDetailEvent.DeleteToggleSource -> overlay.update { current ->
                val dialog = current.deleteDialog ?: return@update current
                current.copy(deleteDialog = dialog.copy(deleteSource = event.checked))
            }
            AlbumDetailEvent.DeleteConfirm -> confirmDelete()
            AlbumDetailEvent.SourceConfirmDismiss -> overlay.update { it.copy(sourceConfirm = null) }
            AlbumDetailEvent.SourceConfirmConfirm -> confirmDeleteSource()
            AlbumDetailEvent.MessageShown -> overlay.update { it.copy(message = null) }
        }
    }

    // region 播放

    private fun playAllOrContinue() {
        val current = state.value
        if (current.tracks.isEmpty()) return
        val continueLabel = current.continueLabel
        launchSafely {
            when (continueLabel.kind) {
                ContinueKind.CONTINUE -> {
                    val trackId = continueLabel.trackIndex
                        ?.let { index -> current.tracks.getOrNull(index - 1)?.trackId }
                    container.playbackConnection.playAlbum(
                        albumId = albumId,
                        startTrackId = trackId,
                        positionMs = continueLabel.positionMs
                    )
                }
                ContinueKind.FINISHED, ContinueKind.NONE -> {
                    container.playbackConnection.playAlbum(
                        albumId = albumId,
                        startTrackId = current.tracks.first().trackId,
                        positionMs = 0L
                    )
                }
            }
        }
    }

    private fun playTrack(trackId: Long) {
        val row = state.value.tracks.firstOrNull { it.trackId == trackId } ?: return
        if (row.unavailable) {
            overlay.update { it.copy(message = AlbumDetailMessage.TrackUnavailable) }
            return
        }
        launchSafely { container.playbackConnection.playTrack(trackId) }
    }

    // endregion

    // region 单集操作

    private fun showActionMenu(trackId: Long) {
        val tracks = state.value.tracks
        val index = tracks.indexOfFirst { it.trackId == trackId }
        if (index < 0) return
        overlay.update {
            it.copy(
                actionMenu = ActionMenuUi(
                    trackId = trackId,
                    title = tracks[index].title,
                    canMoveUp = index > 0,
                    canMoveDown = index < tracks.lastIndex
                )
            )
        }
    }

    private fun openRenameDialog(trackId: Long) {
        val menu = overlay.value.actionMenu
        overlay.update { current ->
            val title = if (menu?.trackId == trackId) menu.title else {
                state.value.tracks.firstOrNull { it.trackId == trackId }?.title ?: return@update current
            }
            current.copy(
                actionMenu = null,
                renameDialog = RenameDialogUi(trackId = trackId, value = title)
            )
        }
    }

    private fun confirmRename() {
        val dialog = overlay.value.renameDialog ?: return
        val title = dialog.value.trim()
        if (title.isEmpty()) {
            overlay.update { it.copy(renameDialog = dialog.copy(error = true)) }
            return
        }
        launchSafely {
            container.trackRepository.rename(dialog.trackId, title)
            overlay.update { current ->
                if (current.renameDialog?.trackId == dialog.trackId) {
                    current.copy(renameDialog = null)
                } else {
                    current
                }
            }
        }
    }

    private fun moveTrack(trackId: Long, delta: Int) {
        overlay.update { it.copy(actionMenu = null) }
        launchSafely {
            val tracks = container.trackRepository.getByAlbumOnce(albumId)
            val index = tracks.indexOfFirst { it.id == trackId }
            val target = index + delta
            if (index < 0 || target !in tracks.indices) return@launchSafely
            val ids = tracks.map { it.id }.toMutableList()
            val temp = ids[index]
            ids[index] = ids[target]
            ids[target] = temp
            container.trackRepository.reorder(albumId, ids)
        }
    }

    private fun removeFromAlbum(trackId: Long) {
        overlay.update { it.copy(actionMenu = null) }
        launchSafely { container.trackRepository.assignToAlbum(trackId, null) }
    }

    private fun openDeleteDialog(trackId: Long) {
        overlay.update { current ->
            val title = current.actionMenu?.takeIf { it.trackId == trackId }?.title
                ?: state.value.tracks.firstOrNull { it.trackId == trackId }?.title
                ?: return@update current
            current.copy(
                actionMenu = null,
                deleteDialog = DeleteTrackDialogUi(trackId = trackId, title = title)
            )
        }
    }

    private fun confirmDelete() {
        val dialog = overlay.value.deleteDialog ?: return
        if (dialog.deleteSource) {
            overlay.update {
                it.copy(sourceConfirm = SourceConfirmUi(dialog.trackId, dialog.title))
            }
            return
        }
        performDelete(dialog.trackId, deleteSource = false)
    }

    private fun confirmDeleteSource() {
        val confirm = overlay.value.sourceConfirm ?: return
        overlay.update { it.copy(deleteDialog = null, sourceConfirm = null) }
        performDelete(confirm.trackId, deleteSource = true)
    }

    private fun performDelete(trackId: Long, deleteSource: Boolean) {
        overlay.update { it.copy(deleteDialog = null, sourceConfirm = null) }
        launchSafely {
            val outcome = container.removeTrackUseCase(trackId, deleteSource)
            val message = when {
                !deleteSource -> AlbumDetailMessage.TrackRemoved
                outcome.failedSourceDeletes > 0 -> AlbumDetailMessage.TrackRemovedSourceFailed(outcome.failedSourceDeletes)
                else -> AlbumDetailMessage.TrackRemovedSourceOk
            }
            overlay.update { it.copy(message = message) }
        }
    }

    // endregion

    private fun buildUi(
        content: Content,
        playback: PlaybackUiState,
        overlayState: Overlay
    ): AlbumDetailUiState {
        val album = content.album
            ?: return AlbumDetailUiState(
                loading = false,
                missing = true,
                albumId = albumId,
                actionMenu = overlayState.actionMenu,
                renameDialog = overlayState.renameDialog,
                deleteDialog = overlayState.deleteDialog,
                sourceConfirm = overlayState.sourceConfirm,
                message = overlayState.message
            )
        val sortedTracks = content.tracks.sortedWith(
            compareBy<Track> { it.sortIndex }.thenBy { it.id }
        )
        val recordsByTrack = content.records.associateBy { it.trackId }
        val progress = AlbumProgressCalculator.build(album.id, sortedTracks, content.records)
        val continueLabel = AlbumProgressCalculator.continueLabel(progress)
        val rows = sortedTracks.mapIndexed { index, track ->
            val record = recordsByTrack[track.id]
            val completed = record?.isCompleted == true
            val progressPercent = when {
                completed -> 100
                record != null && record.durationMs > 0L -> {
                    ((record.positionMs * 100L) / record.durationMs).toInt().coerceIn(0, 100)
                }
                else -> 0
            }
            TrackRowUi(
                trackId = track.id,
                index = index + 1,
                title = track.title,
                durationMs = track.durationMs,
                progressPercent = progressPercent,
                completed = completed,
                unavailable = content.availability[track.id] == false,
                isCurrent = playback.trackId == track.id,
                hasError = playback.error?.trackId == track.id
            )
        }
        val knownDurations = sortedTracks.mapNotNull { it.durationMs }
        val totalDurationMs = if (knownDurations.isEmpty()) null else knownDurations.sum()
        return AlbumDetailUiState(
            loading = false,
            missing = false,
            albumId = album.id,
            name = album.name,
            coverUri = album.coverUri,
            description = album.description,
            ageRange = album.ageRange,
            tags = album.tags,
            tracks = rows,
            totalDurationMs = totalDurationMs,
            percent = progress.percent,
            continueLabel = continueLabel,
            actionMenu = overlayState.actionMenu,
            renameDialog = overlayState.renameDialog,
            deleteDialog = overlayState.deleteDialog,
            sourceConfirm = overlayState.sourceConfirm,
            message = overlayState.message
        )
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "album detail action failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "AlbumDetailViewModel"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
