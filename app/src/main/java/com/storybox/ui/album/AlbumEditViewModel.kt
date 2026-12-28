package com.storybox.ui.album

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storybox.AppContainer
import com.storybox.core.log.AppLog
import com.storybox.domain.model.Album
import com.storybox.domain.model.Track
import com.storybox.domain.usecase.DeleteOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeleteAlbumDialogUi(
    val deleteTracks: Boolean = false,
    val deleteSource: Boolean = false
)

data class AlbumEditUiState(
    val isNew: Boolean = false,
    val loading: Boolean = true,
    val missing: Boolean = false,
    val albumId: Long? = null,
    val name: String = "",
    val description: String = "",
    val ageRange: String = "",
    val tagsText: String = "",
    val coverUri: String? = null,
    val albumTracks: List<Track> = emptyList(),
    val unassignedTracks: List<Track> = emptyList(),
    val saving: Boolean = false,
    val nameError: Boolean = false,
    val coverError: Boolean = false,
    val saveError: Boolean = false,
    val deleteError: Boolean = false,
    val deleteDialog: DeleteAlbumDialogUi? = null,
    val sourceConfirmCount: Int? = null,
    val done: Boolean = false,
    val deleteOutcome: DeleteOutcome? = null
)

sealed interface AlbumEditEvent {
    data object Back : AlbumEditEvent
    data class NameChange(val value: String) : AlbumEditEvent
    data class DescriptionChange(val value: String) : AlbumEditEvent
    data class AgeRangeChange(val value: String) : AlbumEditEvent
    data class TagsChange(val value: String) : AlbumEditEvent
    data class CoverPicked(val uri: String) : AlbumEditEvent
    data object ClearCover : AlbumEditEvent
    data object Save : AlbumEditEvent
    data class AddUnassigned(val trackId: Long) : AlbumEditEvent
    data class RemoveFromAlbum(val trackId: Long) : AlbumEditEvent
    data object OpenDeleteAlbum : AlbumEditEvent
    data object DismissDeleteAlbum : AlbumEditEvent
    data class ToggleDeleteTracks(val checked: Boolean) : AlbumEditEvent
    data class ToggleDeleteSource(val checked: Boolean) : AlbumEditEvent
    data object ConfirmDeleteAlbum : AlbumEditEvent
    data object DismissSourceConfirm : AlbumEditEvent
    data object ConfirmSourceDelete : AlbumEditEvent
}

/**
 * 专辑编辑（家长锁保护，由进入路由前校验）：
 * - 名称/简介/适用年龄区间/标签/封面；封面在保存时复制到 files/covers/album_{id}.jpg；
 * - 从“未归类单集”加入专辑或移出专辑；
 * - 删除专辑：默认仅删专辑（单集变未归类），可逐项勾选“同时删除单集条目”与“同时删除源音频文件”，后者需二次确认。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumEditViewModel(
    private val albumId: Long?,
    private val container: AppContainer
) : ViewModel() {

    private data class FormState(
        val loading: Boolean = true,
        val missing: Boolean = false,
        val name: String = "",
        val description: String = "",
        val ageRange: String = "",
        val tagsText: String = "",
        val savedCoverUri: String? = null,
        val pendingCoverUri: String? = null,
        val coverCleared: Boolean = false,
        val saving: Boolean = false,
        val nameError: Boolean = false,
        val coverError: Boolean = false,
        val saveError: Boolean = false,
        val deleteError: Boolean = false,
        val deleteDialog: DeleteAlbumDialogUi? = null,
        val sourceConfirmCount: Int? = null,
        val done: Boolean = false,
        val deleteOutcome: DeleteOutcome? = null
    )

    private val form = MutableStateFlow(FormState(loading = albumId != null))

    /** 新建专辑在首次保存成功或部分成功后才有 id，用于后续重试、添加单集与删除。 */
    private val currentAlbumId = MutableStateFlow<Long?>(albumId)

    private val albumTracksFlow: Flow<List<Track>> = currentAlbumId.flatMapLatest { id ->
        if (id != null) container.trackRepository.observeByAlbum(id) else flowOf(emptyList())
    }

    private val unassignedTracksFlow: Flow<List<Track>> = currentAlbumId.flatMapLatest { id ->
        if (id != null) container.trackRepository.observeUnassigned() else flowOf(emptyList())
    }

    val state: StateFlow<AlbumEditUiState> = combine(
        form,
        currentAlbumId,
        albumTracksFlow,
        unassignedTracksFlow
    ) { current, id, albumTracks, unassigned ->
        val displayCover = when {
            current.pendingCoverUri != null -> current.pendingCoverUri
            current.coverCleared -> null
            else -> current.savedCoverUri
        }
        AlbumEditUiState(
            isNew = id == null,
            loading = current.loading && albumId != null,
            missing = current.missing,
            albumId = id,
            name = current.name,
            description = current.description,
            ageRange = current.ageRange,
            tagsText = current.tagsText,
            coverUri = displayCover,
            albumTracks = albumTracks,
            unassignedTracks = unassigned,
            saving = current.saving,
            nameError = current.nameError,
            coverError = current.coverError,
            saveError = current.saveError,
            deleteError = current.deleteError,
            deleteDialog = current.deleteDialog,
            sourceConfirmCount = current.sourceConfirmCount,
            done = current.done,
            deleteOutcome = current.deleteOutcome
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AlbumEditUiState(isNew = albumId == null, loading = albumId != null)
    )

    init {
        if (albumId != null) {
            viewModelScope.launch {
                try {
                    val album = container.albumRepository.getById(albumId)
                    if (album == null) {
                        form.update { it.copy(loading = false, missing = true) }
                    } else {
                        form.update {
                            it.copy(
                                loading = false,
                                name = album.name,
                                description = album.description,
                                ageRange = album.ageRange,
                                tagsText = album.tags.joinToString(", "),
                                savedCoverUri = album.coverUri
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.e(TAG, "load album failed for albumId=$albumId", e)
                    form.update { it.copy(loading = false, missing = true) }
                }
            }
        }
    }

    fun onEvent(event: AlbumEditEvent) {
        when (event) {
            AlbumEditEvent.Back -> Unit // 导航由 Route 处理
            is AlbumEditEvent.NameChange -> form.update {
                it.copy(name = event.value, nameError = false, saveError = false)
            }
            is AlbumEditEvent.DescriptionChange -> form.update {
                it.copy(description = event.value, saveError = false)
            }
            is AlbumEditEvent.AgeRangeChange -> form.update {
                it.copy(ageRange = event.value, saveError = false)
            }
            is AlbumEditEvent.TagsChange -> form.update {
                it.copy(tagsText = event.value, saveError = false)
            }
            is AlbumEditEvent.CoverPicked -> form.update {
                it.copy(
                    pendingCoverUri = event.uri,
                    coverCleared = false,
                    coverError = false,
                    saveError = false
                )
            }
            AlbumEditEvent.ClearCover -> form.update {
                it.copy(pendingCoverUri = null, coverCleared = true, coverError = false)
            }
            AlbumEditEvent.Save -> save()
            is AlbumEditEvent.AddUnassigned -> addUnassigned(event.trackId)
            is AlbumEditEvent.RemoveFromAlbum -> removeFromAlbum(event.trackId)
            AlbumEditEvent.OpenDeleteAlbum -> form.update {
                it.copy(deleteDialog = DeleteAlbumDialogUi())
            }
            AlbumEditEvent.DismissDeleteAlbum -> form.update { it.copy(deleteDialog = null) }
            is AlbumEditEvent.ToggleDeleteTracks -> form.update { current ->
                val dialog = current.deleteDialog ?: return@update current
                current.copy(
                    deleteDialog = dialog.copy(
                        deleteTracks = event.checked,
                        deleteSource = if (event.checked) dialog.deleteSource else false
                    )
                )
            }
            is AlbumEditEvent.ToggleDeleteSource -> form.update { current ->
                val dialog = current.deleteDialog ?: return@update current
                if (!dialog.deleteTracks) return@update current
                current.copy(deleteDialog = dialog.copy(deleteSource = event.checked))
            }
            AlbumEditEvent.ConfirmDeleteAlbum -> confirmDeleteAlbum()
            AlbumEditEvent.DismissSourceConfirm -> form.update { it.copy(sourceConfirmCount = null) }
            AlbumEditEvent.ConfirmSourceDelete -> {
                if (form.value.sourceConfirmCount == null) return
                performDeleteAlbum(deleteTracks = true, deleteSource = true)
            }
        }
    }

    private fun addUnassigned(trackId: Long) {
        val id = currentAlbumId.value ?: return
        launchSafely { container.trackRepository.assignToAlbum(trackId, id) }
    }

    private fun removeFromAlbum(trackId: Long) {
        launchSafely { container.trackRepository.assignToAlbum(trackId, null) }
    }

    private fun save() {
        val current = form.value
        if (current.saving || current.loading) return
        val name = current.name.trim()
        if (name.isEmpty()) {
            form.update { it.copy(nameError = true) }
            return
        }
        form.update {
            it.copy(saving = true, nameError = false, coverError = false, saveError = false)
        }
        viewModelScope.launch {
            try {
                val tags = parseTags(current.tagsText)
                val description = current.description.trim()
                val ageRange = current.ageRange.trim()
                val existingId = currentAlbumId.value
                val id: Long = if (existingId == null) {
                    val newId = container.albumRepository.create(
                        Album(
                            name = name,
                            description = description,
                            ageRange = ageRange,
                            tags = tags,
                            coverUri = null
                        )
                    )
                    currentAlbumId.value = newId
                    newId
                } else {
                    val existing = container.albumRepository.getById(existingId)
                    if (existing == null) {
                        form.update { it.copy(saving = false, missing = true) }
                        return@launch
                    }
                    val cover = when {
                        current.pendingCoverUri != null -> existing.coverUri
                        current.coverCleared -> null
                        else -> existing.coverUri
                    }
                    container.albumRepository.update(
                        existing.copy(
                            name = name,
                            description = description,
                            ageRange = ageRange,
                            tags = tags,
                            coverUri = cover
                        )
                    )
                    existingId
                }
                val pendingCover = current.pendingCoverUri
                if (pendingCover != null) {
                    val savedUri = container.coverStore.copyImageToCover(id, Uri.parse(pendingCover))
                    if (savedUri == null) {
                        form.update { it.copy(saving = false, coverError = true) }
                        return@launch
                    }
                    container.albumRepository.updateCover(id, savedUri)
                    form.update {
                        it.copy(
                            pendingCoverUri = null,
                            savedCoverUri = savedUri,
                            coverCleared = false
                        )
                    }
                } else if (current.coverCleared) {
                    container.coverStore.deleteCover(id)
                    container.albumRepository.updateCover(id, null)
                    form.update { it.copy(savedCoverUri = null, coverCleared = false) }
                }
                form.update { it.copy(saving = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "save album failed", e)
                form.update { it.copy(saving = false, saveError = true) }
            }
        }
    }

    private fun confirmDeleteAlbum() {
        val dialog = form.value.deleteDialog ?: return
        if (dialog.deleteSource) {
            val count = state.value.albumTracks.size
            form.update { it.copy(sourceConfirmCount = count) }
            return
        }
        performDeleteAlbum(dialog.deleteTracks, deleteSource = false)
    }

    private fun performDeleteAlbum(deleteTracks: Boolean, deleteSource: Boolean) {
        val id = currentAlbumId.value ?: return
        form.update { it.copy(deleteDialog = null, sourceConfirmCount = null, deleteError = false) }
        viewModelScope.launch {
            try {
                val outcome = container.deleteAlbumUseCase(id, deleteTracks, deleteSource)
                container.coverStore.deleteCover(id)
                form.update { it.copy(done = true, deleteOutcome = outcome) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "delete album failed for albumId=$id", e)
                form.update { it.copy(deleteError = true) }
            }
        }
    }

    private fun parseTags(text: String): List<String> {
        return text.split(',', '，', '、')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "album edit action failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "AlbumEditViewModel"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
