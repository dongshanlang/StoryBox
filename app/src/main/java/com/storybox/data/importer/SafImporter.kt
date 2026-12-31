package com.storybox.data.importer

import android.content.Context
import android.net.Uri
import com.storybox.core.log.AppLog
import com.storybox.core.result.AppResult
import com.storybox.core.result.ErrorCode
import com.storybox.core.time.TimeSource
import com.storybox.data.file.CoverStore
import com.storybox.data.file.SafPermissionStore
import com.storybox.domain.model.Album
import com.storybox.domain.model.Track
import com.storybox.domain.repository.AlbumRepository
import com.storybox.domain.repository.AudioImportRepository
import com.storybox.domain.repository.DirectoryAudio
import com.storybox.domain.repository.DirectoryImportProgress
import com.storybox.domain.repository.DirectoryImportSummary
import com.storybox.domain.repository.DirectoryScanOutcome
import com.storybox.domain.repository.ImportProgress
import com.storybox.domain.repository.ImportSummary
import com.storybox.domain.repository.ScannedAudio
import com.storybox.domain.repository.ScanOutcome
import com.storybox.domain.repository.TrackRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * SAF 导入编排：
 * 持久权限 → 扫描（AudioScanner）→ 去重（DuplicateResolver）→ 并发 2 探测元数据 →
 * 每 20 条一个事务入库 → 首集内嵌封面落盘（仅当专辑无封面）。
 */
class SafImporter(
    @Suppress("unused") private val context: Context,
    private val scanner: AudioScanner,
    private val probe: MediaMetadataProbe,
    private val duplicateResolver: DuplicateResolver,
    private val permissionStore: SafPermissionStore,
    private val trackRepository: TrackRepository,
    private val albumRepository: AlbumRepository,
    private val coverStore: CoverStore,
    private val clock: TimeSource
) : AudioImportRepository {

    override suspend fun persistAndScan(treeUri: String): AppResult<ScanOutcome> {
        val uri = try {
            Uri.parse(treeUri)
        } catch (e: Exception) {
            AppLog.e(TAG, "parse tree uri failed", e)
            return AppResult.Err(ErrorCode.IO, "目录地址无效")
        }
        if (!permissionStore.persist(uri)) {
            return AppResult.Err(ErrorCode.PERMISSION, "无法保存目录访问权限")
        }
        return try {
            AppResult.Ok(scanner.scan(uri))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "scan folder failed", e)
            AppResult.Err(ErrorCode.IO, "扫描目录失败")
        }
    }

    override suspend fun persistAndScanDirectories(treeUri: String): AppResult<DirectoryScanOutcome> {
        val uri = try {
            Uri.parse(treeUri)
        } catch (e: Exception) {
            AppLog.e(TAG, "parse tree uri failed", e)
            return AppResult.Err(ErrorCode.IO, "目录地址无效")
        }
        if (!permissionStore.persist(uri)) {
            return AppResult.Err(ErrorCode.PERMISSION, "无法保存目录访问权限")
        }
        return try {
            AppResult.Ok(scanner.scanDirectories(uri))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "scan directories failed", e)
            AppResult.Err(ErrorCode.IO, "扫描目录失败")
        }
    }

    override suspend fun importIntoAlbum(
        albumId: Long,
        files: List<ScannedAudio>,
        includeDuplicates: Boolean,
        onProgress: (ImportProgress) -> Unit
    ): ImportSummary = withContext(Dispatchers.IO) {
        val total = files.size
        var processed = 0
        var imported = 0
        var skipped = 0
        var failed = 0
        var coverBytes: ByteArray? = null
        val skippedDuplicates = mutableListOf<ScannedAudio>()

        onProgress(ImportProgress(total = total, duplicateFiles = skippedDuplicates.toList()))

        for (batch in files.chunked(BATCH_SIZE)) {
            currentCoroutineContext().ensureActive()
            val toProbe = mutableListOf<ScannedAudio>()
            for (ref in batch) {
                when (duplicateResolver.resolve(albumId, ref)) {
                    DuplicateState.SAME_URI -> {
                        skipped++
                        processed++
                    }
                    DuplicateState.SAME_NAME_AND_SIZE -> {
                        if (includeDuplicates) {
                            toProbe += ref
                        } else {
                            skipped++
                            processed++
                            skippedDuplicates += ref
                        }
                    }
                    DuplicateState.NONE -> toProbe += ref
                }
            }
            if (toProbe.isEmpty()) {
                onProgress(
                    ImportProgress(
                        total = total,
                        processed = processed,
                        imported = imported,
                        skipped = skipped,
                        failed = failed,
                        currentFileName = null,
                        duplicateFiles = skippedDuplicates.toList()
                    )
                )
                continue
            }

            onProgress(
                ImportProgress(
                    total = total,
                    processed = processed,
                    imported = imported,
                    skipped = skipped,
                    failed = failed,
                    currentFileName = toProbe.first().displayName,
                    duplicateFiles = skippedDuplicates.toList()
                )
            )

            val probed = probeBatch(toProbe)
            val now = clock.now()
            val tracks = probed.map { (ref, result) ->
                val ok = result as? ProbeResult.Ok
                if (ok == null) failed++
                if (coverBytes == null && ok?.coverBytes?.isNotEmpty() == true) {
                    coverBytes = ok.coverBytes
                }
                val metaTitle = ok?.metaTitle?.trim().orEmpty()
                val title = metaTitle.ifEmpty { stripExtension(ref.displayName) }
                Track(
                    albumId = albumId,
                    title = title,
                    fileUri = ref.uri,
                    fileName = ref.displayName,
                    durationMs = ok?.durationMs,
                    fileSize = ref.size,
                    lastModified = ref.lastModified,
                    createdAt = now,
                    updatedAt = now
                )
            }
            val insertedIds = trackRepository.insertBatch(albumId, tracks)
            imported += insertedIds.size
            processed += probed.size
            onProgress(
                ImportProgress(
                    total = total,
                    processed = processed,
                    imported = imported,
                    skipped = skipped,
                    failed = failed,
                    currentFileName = probed.lastOrNull()?.first?.displayName,
                    duplicateFiles = skippedDuplicates.toList()
                )
            )
        }

        // 已提交批次保留；若协程在此之后被取消，封面保存可能未执行，这是可接受的降级。
        coroutineScope {
            currentCoroutineContext().ensureActive()
            coverBytes?.let { applyCoverIfEmpty(albumId, it) }
        }

        onProgress(
            ImportProgress(
                total = total,
                processed = total,
                imported = imported,
                skipped = skipped,
                failed = failed,
                currentFileName = null,
                duplicateFiles = skippedDuplicates.toList()
            )
        )
        ImportSummary(
            total = total,
            imported = imported,
            skipped = skipped,
            failed = failed,
            skippedDuplicates = skippedDuplicates
        )
    }

    override suspend fun importDirectories(
        groups: List<DirectoryAudio>,
        onProgress: (DirectoryImportProgress) -> Unit
    ): DirectoryImportSummary = withContext(Dispatchers.IO) {
        val total = groups.sumOf { it.files.size }
        var processed = 0
        var imported = 0
        var failed = 0
        var skipped = 0
        var albumsCreated = 0
        var albumsMerged = 0
        var albumsDropped = 0

        for (group in groups) {
            currentCoroutineContext().ensureActive()
            onProgress(
                DirectoryImportProgress(
                    total = total,
                    processed = processed,
                    imported = imported,
                    failed = failed,
                    currentAlbumName = group.albumName
                )
            )
            if (group.files.isEmpty()) continue

            // 按名称合并：目录名已存在同名故事集时复用，向其追加导入并跨专辑去重。
            val existingAlbum = albumRepository.findByName(group.albumName)
            val albumId = existingAlbum?.id
                ?: albumRepository.create(Album(name = group.albumName))
            var groupImported = 0
            try {
                val summary = importIntoAlbum(albumId, group.files, includeDuplicates = false) { p ->
                    // 逐文件进度在此处不向上汇报，保持目录级进度观感。
                }
                groupImported = summary.imported
                imported += summary.imported
                failed += summary.failed
                skipped += summary.skipped
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "import directory group failed: ${group.albumName}", e)
                failed += group.files.size
            }
            processed += group.files.size

            if (groupImported > 0) {
                if (existingAlbum == null) albumsCreated++ else albumsMerged++
            } else if (existingAlbum == null) {
                // 该目录没有任何单集成功入库，且是本次新建的空故事集，回收避免产生空专辑。
                // 复用已有同名故事集时，即使 0 集入库也不删除原故事集。
                try {
                    albumRepository.deleteAlbum(albumId, deleteTracks = false)
                    albumsDropped++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w(TAG, "drop empty album failed id=$albumId", e)
                }
            }

            // 目录内识别的封面：仅对本次新建的故事集生效；复用已有同名集不覆盖其封面。
            if (existingAlbum == null && groupImported > 0 && group.coverUri != null) {
                try {
                    val saved = coverStore.copyImageToCover(albumId, Uri.parse(group.coverUri))
                    if (saved != null) {
                        albumRepository.updateCover(albumId, saved)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w(TAG, "apply directory cover failed for albumId=$albumId", e)
                }
            }
            onProgress(
                DirectoryImportProgress(
                    total = total,
                    processed = processed,
                    imported = imported,
                    failed = failed,
                    currentAlbumName = null
                )
            )
        }

        DirectoryImportSummary(
            total = total,
            imported = imported,
            failed = failed,
            skipped = skipped,
            albumsCreated = albumsCreated,
            albumsMerged = albumsMerged,
            albumsDropped = albumsDropped
        )
    }

    private suspend fun probeBatch(
        refs: List<ScannedAudio>
    ): List<Pair<ScannedAudio, ProbeResult>> = coroutineScope {
        val semaphore = Semaphore(PROBE_CONCURRENCY)
        refs.map { ref ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val result = try {
                        probe.probe(Uri.parse(ref.uri))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.e(TAG, "probe failed", e)
                        ProbeResult.Failed(e.message ?: "解析失败")
                    }
                    ref to result
                }
            }
        }.awaitAll()
    }

    private suspend fun applyCoverIfEmpty(albumId: Long, bytes: ByteArray) {
        try {
            val album = albumRepository.getById(albumId) ?: return
            if (!album.coverUri.isNullOrBlank()) return
            val savedUri = coverStore.saveEmbeddedCover(albumId, bytes) ?: return
            albumRepository.updateCover(albumId, savedUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "apply embedded cover failed for albumId=$albumId", e)
        }
    }

    private fun stripExtension(name: String): String {
        val index = name.lastIndexOf('.')
        return if (index > 0) name.substring(0, index) else name
    }

    companion object {
        private const val TAG = "SafImporter"
        const val BATCH_SIZE = 20
        const val PROBE_CONCURRENCY = 2
    }
}
