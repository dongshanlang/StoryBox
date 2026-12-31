package com.storybox.ui.importflow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storybox.AppContainer
import com.storybox.core.log.AppLog
import com.storybox.core.result.AppResult
import com.storybox.core.result.ErrorCode
import com.storybox.domain.model.Album
import com.storybox.domain.repository.DirectoryAudio
import com.storybox.domain.repository.DirectoryImportProgress
import com.storybox.domain.repository.DirectoryImportSummary
import com.storybox.domain.repository.ImportProgress
import com.storybox.domain.repository.ImportSummary
import com.storybox.domain.repository.ScannedAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ImportStep { IDLE, SCANNING, EMPTY, CHOOSE, CHOOSE_DIR, IMPORTING, IMPORTING_DIR, FINISHED }

enum class ImportError { SCAN, PERMISSION, NO_ALBUM, NAME_REQUIRED, IMPORT }

data class ImportAlbumOption(
    val id: Long,
    val name: String,
    val trackCount: Int
)

data class ImportUiState(
    val step: ImportStep = ImportStep.IDLE,
    val albums: List<ImportAlbumOption> = emptyList(),
    val scannedCount: Int = 0,
    val scannedSkippedDirs: Int = 0,
    val useNewAlbum: Boolean = true,
    val selectedAlbumId: Long? = null,
    val newAlbumName: String = "",
    val directoryGroups: List<DirectoryAudio> = emptyList(),
    val progress: ImportProgress = ImportProgress(),
    val dirProgress: DirectoryImportProgress = DirectoryImportProgress(),
    val summary: ImportSummary? = null,
    val dirSummary: DirectoryImportSummary? = null,
    val cancelled: Boolean = false,
    val error: ImportError? = null
)

sealed interface ImportEvent {
    data object Back : ImportEvent
    data object PickFolder : ImportEvent
    data object PickFolderForDirs : ImportEvent
    data class FolderPicked(val treeUri: String) : ImportEvent
    data class FolderPickedForDirs(val treeUri: String) : ImportEvent
    data class SelectAlbum(val albumId: Long) : ImportEvent
    data object SelectNewAlbum : ImportEvent
    data class NewAlbumNameChange(val value: String) : ImportEvent
    data object StartImport : ImportEvent
    data object StartDirectoryImport : ImportEvent
    data object CancelImport : ImportEvent
    data object ImportDuplicatesAnyway : ImportEvent
    data object DismissError : ImportEvent
    data object BackHome : ImportEvent
}

/**
 * 导入流程状态机：Idle → Scanning → Empty / ChooseAlbum → Importing → Finished。
 * 导入中取消可保留已提交批次（每 20 条一个事务）；已完成的结果允许对“同名同大小”文件显式“仍然导入”。
 */
class ImportViewModel(private val container: AppContainer) : ViewModel() {

    private data class Internal(
        val step: ImportStep = ImportStep.IDLE,
        val scannedFiles: List<ScannedAudio> = emptyList(),
        val skippedDirs: Int = 0,
        val useNewAlbum: Boolean = true,
        val selectedAlbumId: Long? = null,
        val newAlbumName: String = "",
        val directoryGroups: List<DirectoryAudio> = emptyList(),
        val progress: ImportProgress = ImportProgress(),
        val dirProgress: DirectoryImportProgress = DirectoryImportProgress(),
        val summary: ImportSummary? = null,
        val dirSummary: DirectoryImportSummary? = null,
        val cancelled: Boolean = false,
        val error: ImportError? = null
    )

    private val internal = MutableStateFlow(Internal())

    private val albumsFlow: Flow<List<ImportAlbumOption>> = combine(
        container.albumRepository.observeAll(),
        container.trackRepository.observeAll()
    ) { albums, tracks ->
        val counts = tracks.filter { it.albumId != null }
            .groupingBy { it.albumId!! }
            .eachCount()
        albums.map { album ->
            ImportAlbumOption(id = album.id, name = album.name, trackCount = counts[album.id] ?: 0)
        }
    }

    val state: StateFlow<ImportUiState> = combine(internal, albumsFlow) { data, albums ->
        ImportUiState(
            step = data.step,
            albums = albums,
            scannedCount = data.scannedFiles.size,
            scannedSkippedDirs = data.skippedDirs,
            useNewAlbum = data.useNewAlbum,
            selectedAlbumId = data.selectedAlbumId,
            newAlbumName = data.newAlbumName,
            directoryGroups = data.directoryGroups,
            progress = data.progress,
            dirProgress = data.dirProgress,
            summary = data.summary,
            dirSummary = data.dirSummary,
            cancelled = data.cancelled,
            error = data.error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = ImportUiState()
    )

    private var scanJob: Job? = null
    private var importJob: Job? = null
    private var startingImport: Boolean = false
    private var cancelRequested: Boolean = false
    private var lastProgress: ImportProgress = ImportProgress()
    private var importAlbumId: Long? = null

    fun onEvent(event: ImportEvent) {
        when (event) {
            ImportEvent.Back -> Unit // 导航由 Route 处理
            ImportEvent.PickFolder -> Unit // SAF 选择器由 UI 启动
            ImportEvent.PickFolderForDirs -> Unit // SAF 选择器由 UI 启动
            is ImportEvent.FolderPicked -> scanFolder(event.treeUri)
            is ImportEvent.FolderPickedForDirs -> scanDirectories(event.treeUri)
            is ImportEvent.SelectAlbum -> internal.update {
                it.copy(useNewAlbum = false, selectedAlbumId = event.albumId, error = null)
            }
            ImportEvent.SelectNewAlbum -> internal.update {
                it.copy(
                    useNewAlbum = true,
                    error = if (it.error == ImportError.NO_ALBUM) null else it.error
                )
            }
            is ImportEvent.NewAlbumNameChange -> internal.update {
                it.copy(
                    newAlbumName = event.value,
                    error = if (it.error == ImportError.NAME_REQUIRED) null else it.error
                )
            }
            ImportEvent.StartImport -> startImport()
            ImportEvent.StartDirectoryImport -> startDirectoryImport()
            ImportEvent.CancelImport -> cancelImport()
            ImportEvent.ImportDuplicatesAnyway -> importDuplicatesAnyway()
            ImportEvent.DismissError -> internal.update { it.copy(error = null) }
            ImportEvent.BackHome -> Unit // 导航由 Route 处理
        }
    }

    private fun scanDirectories(treeUri: String) {
        scanJob?.cancel()
        importJob?.cancel()
        importAlbumId = null
        internal.value = Internal(step = ImportStep.SCANNING)
        scanJob = viewModelScope.launch {
            when (val result = container.audioImportRepository.persistAndScanDirectories(treeUri)) {
                is AppResult.Ok -> {
                    val outcome = result.data
                    val groups = outcome.groups
                    if (groups.isEmpty()) {
                        internal.update {
                            it.copy(
                                step = ImportStep.EMPTY,
                                directoryGroups = emptyList(),
                                skippedDirs = outcome.skippedDirs
                            )
                        }
                    } else {
                        internal.update {
                            it.copy(
                                step = ImportStep.CHOOSE_DIR,
                                directoryGroups = groups,
                                skippedDirs = outcome.skippedDirs
                            )
                        }
                    }
                }
                is AppResult.Err -> {
                    val error = if (result.code == ErrorCode.PERMISSION) {
                        ImportError.PERMISSION
                    } else {
                        ImportError.SCAN
                    }
                    internal.update { it.copy(step = ImportStep.IDLE, error = error) }
                }
            }
        }
    }

    private fun scanFolder(treeUri: String) {
        scanJob?.cancel()
        importJob?.cancel()
        importAlbumId = null
        internal.value = Internal(step = ImportStep.SCANNING)
        scanJob = viewModelScope.launch {
            when (val result = container.audioImportRepository.persistAndScan(treeUri)) {
                is AppResult.Ok -> {
                    val outcome = result.data
                    if (outcome.files.isEmpty()) {
                        internal.update {
                            it.copy(
                                step = ImportStep.EMPTY,
                                scannedFiles = emptyList(),
                                skippedDirs = outcome.skippedDirs
                            )
                        }
                    } else {
                        val albums = try {
                            container.albumRepository.observeAll().first()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            AppLog.w(TAG, "read albums for import failed", e)
                            emptyList()
                        }
                        internal.update {
                            it.copy(
                                step = ImportStep.CHOOSE,
                                scannedFiles = outcome.files,
                                skippedDirs = outcome.skippedDirs,
                                useNewAlbum = albums.isEmpty(),
                                selectedAlbumId = albums.firstOrNull()?.id,
                                newAlbumName = ""
                            )
                        }
                    }
                }
                is AppResult.Err -> {
                    val error = if (result.code == ErrorCode.PERMISSION) {
                        ImportError.PERMISSION
                    } else {
                        ImportError.SCAN
                    }
                    internal.update { it.copy(step = ImportStep.IDLE, error = error) }
                }
            }
        }
    }

    private fun startImport() {
        val data = internal.value
        if (data.step != ImportStep.CHOOSE || startingImport) return
        startingImport = true
        viewModelScope.launch {
            try {
                val albumId = resolveTargetAlbum(data) ?: return@launch
                importAlbumId = albumId
                launchImport(
                    albumId = albumId,
                    files = data.scannedFiles,
                    includeDuplicates = false,
                    baseSummary = null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "prepare import failed", e)
                internal.update { it.copy(error = ImportError.IMPORT) }
            } finally {
                startingImport = false
            }
        }
    }

    private suspend fun resolveTargetAlbum(data: Internal): Long? {
        if (data.useNewAlbum) {
            val name = data.newAlbumName.trim()
            if (name.isEmpty()) {
                internal.update { it.copy(error = ImportError.NAME_REQUIRED) }
                return null
            }
            return container.albumRepository.create(Album(name = name))
        }
        val id = data.selectedAlbumId
        if (id == null || container.albumRepository.getById(id) == null) {
            internal.update { it.copy(error = ImportError.NO_ALBUM, selectedAlbumId = null) }
            return null
        }
        return id
    }

    private fun launchImport(
        albumId: Long,
        files: List<ScannedAudio>,
        includeDuplicates: Boolean,
        baseSummary: ImportSummary?
    ) {
        cancelRequested = false
        lastProgress = ImportProgress(total = files.size)
        internal.update {
            it.copy(
                step = ImportStep.IMPORTING,
                progress = lastProgress,
                summary = null,
                cancelled = false,
                error = null
            )
        }
        importJob = viewModelScope.launch {
            try {
                val summary = container.audioImportRepository.importIntoAlbum(
                    albumId = albumId,
                    files = files,
                    includeDuplicates = includeDuplicates
                ) { progress ->
                    lastProgress = progress
                    internal.update { it.copy(progress = progress) }
                }
                val merged = mergeSummary(baseSummary, summary)
                internal.update {
                    it.copy(
                        step = ImportStep.FINISHED,
                        summary = merged,
                        cancelled = false
                    )
                }
            } catch (e: CancellationException) {
                if (!cancelRequested) throw e
                val partial = ImportSummary(
                    total = files.size,
                    imported = lastProgress.imported,
                    skipped = lastProgress.skipped,
                    failed = lastProgress.failed,
                    skippedDuplicates = lastProgress.duplicateFiles
                )
                val merged = mergeSummary(baseSummary, partial)
                internal.update {
                    it.copy(step = ImportStep.FINISHED, summary = merged, cancelled = true)
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "import failed", e)
                internal.update { it.copy(step = ImportStep.CHOOSE, error = ImportError.IMPORT) }
            } finally {
                cancelRequested = false
            }
        }
    }

    private fun cancelImport() {
        val step = internal.value.step
        if (step != ImportStep.IMPORTING && step != ImportStep.IMPORTING_DIR) return
        cancelRequested = true
        importJob?.cancel()
    }

    private fun startDirectoryImport() {
        val data = internal.value
        if (data.step != ImportStep.CHOOSE_DIR || startingImport) return
        if (data.directoryGroups.isEmpty()) return
        startingImport = true
        cancelRequested = false
        internal.update {
            it.copy(
                step = ImportStep.IMPORTING_DIR,
                dirProgress = DirectoryImportProgress(
                    total = data.directoryGroups.sumOf { g -> g.files.size }
                ),
                dirSummary = null,
                cancelled = false,
                error = null
            )
        }
        importJob = viewModelScope.launch {
            try {
                val summary = container.audioImportRepository.importDirectories(
                    groups = data.directoryGroups
                ) { progress ->
                    internal.update { it.copy(dirProgress = progress) }
                }
                internal.update {
                    it.copy(step = ImportStep.FINISHED, dirSummary = summary, cancelled = false)
                }
            } catch (e: CancellationException) {
                if (!cancelRequested) throw e
                internal.update { it.copy(step = ImportStep.IDLE, cancelled = true) }
            } catch (e: Exception) {
                AppLog.e(TAG, "directory import failed", e)
                internal.update { it.copy(step = ImportStep.CHOOSE_DIR, error = ImportError.IMPORT) }
            } finally {
                startingImport = false
                cancelRequested = false
            }
        }
    }

    private fun importDuplicatesAnyway() {
        val data = internal.value
        if (data.step != ImportStep.FINISHED || startingImport) return
        val summary = data.summary ?: return
        val duplicates = summary.skippedDuplicates
        if (duplicates.isEmpty()) return
        val albumId = importAlbumId ?: return
        startingImport = true
        viewModelScope.launch {
            try {
                if (container.albumRepository.getById(albumId) == null) {
                    internal.update { it.copy(step = ImportStep.CHOOSE, error = ImportError.NO_ALBUM) }
                    return@launch
                }
                launchImport(
                    albumId = albumId,
                    files = duplicates,
                    includeDuplicates = true,
                    baseSummary = summary
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "import duplicates failed", e)
                internal.update { it.copy(error = ImportError.IMPORT) }
            } finally {
                startingImport = false
            }
        }
    }

    private fun mergeSummary(base: ImportSummary?, extra: ImportSummary): ImportSummary {
        if (base == null) return extra
        return ImportSummary(
            total = base.total,
            imported = base.imported + extra.imported,
            skipped = base.skipped + extra.skipped,
            failed = base.failed + extra.failed,
            skippedDuplicates = extra.skippedDuplicates
        )
    }

    companion object {
        private const val TAG = "ImportViewModel"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
