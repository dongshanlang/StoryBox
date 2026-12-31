package com.storybox.domain.repository

import com.storybox.core.result.AppResult

/** 扫描阶段产出的音频文件引用（URI 统一为字符串）。 */
data class ScannedAudio(
    val uri: String,
    val displayName: String,
    val size: Long,
    val lastModified: Long
)

data class ScanOutcome(
    val files: List<ScannedAudio> = emptyList(),
    val skippedDirs: Int = 0
)

/** 一个目录（按其名称建一个故事集）及其下的音频文件。 */
data class DirectoryAudio(
    val albumName: String,
    val files: List<ScannedAudio>,
    /** 目录内识别出的封面图片 URI（cover/folder.*），可为空。 */
    val coverUri: String? = null
)

/** 递归目录扫描结果：每个含音频的目录一个 group。 */
data class DirectoryScanOutcome(
    val groups: List<DirectoryAudio> = emptyList(),
    val skippedDirs: Int = 0
)

/** 按目录批量建集导入的结果汇总。 */
data class DirectoryImportSummary(
    val total: Int = 0,
    val imported: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
    /** 成功创建且至少导入一集的故事集数量。 */
    val albumsCreated: Int = 0,
    /** 复用了同名已有故事集并向其追加导入的目录数。 */
    val albumsMerged: Int = 0,
    /** 因未导入任何单集而被回滚删除的空故事集数量。 */
    val albumsDropped: Int = 0
)

data class ImportProgress(
    val total: Int = 0,
    val processed: Int = 0,
    val imported: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val currentFileName: String? = null,
    /** 到目前为止因“同名同大小”被跳过的文件（用于取消后的部分结果展示）。 */
    val duplicateFiles: List<ScannedAudio> = emptyList()
)

/** 按目录批量导入的进度（供进度 UI 展示）。 */
data class DirectoryImportProgress(
    val total: Int = 0,
    val processed: Int = 0,
    val imported: Int = 0,
    val failed: Int = 0,
    val currentAlbumName: String? = null
)

data class ImportSummary(
    val total: Int = 0,
    val imported: Int = 0,
    val skipped: Int = 0,
    /** 已入库但元数据探测失败（时长未知）的数量，是 imported 的子集。 */
    val failed: Int = 0,
    /** 因“同名同大小”被跳过、可在结果页显式“仍然导入”的文件。 */
    val skippedDuplicates: List<ScannedAudio> = emptyList()
)

interface AudioImportRepository {
    /** 持久化 SAF tree 权限并扫描目录（不写数据库）。 */
    suspend fun persistAndScan(treeUri: String): AppResult<ScanOutcome>

    /** 持久化 SAF tree 权限并按目录结构扫描：每个含音频的目录一个 group。 */
    suspend fun persistAndScanDirectories(treeUri: String): AppResult<DirectoryScanOutcome>

    /** 扫描目录并把音频导入到指定专辑：每 20 条一个事务，可取消且已提交批次保留。 */
    suspend fun importIntoAlbum(
        albumId: Long,
        files: List<ScannedAudio>,
        includeDuplicates: Boolean,
        onProgress: (ImportProgress) -> Unit
    ): ImportSummary

    /** 按目录批量导入：每个 group 按其名称建一个故事集并导入其下音频。 */
    suspend fun importDirectories(
        groups: List<DirectoryAudio>,
        onProgress: (DirectoryImportProgress) -> Unit
    ): DirectoryImportSummary
}
