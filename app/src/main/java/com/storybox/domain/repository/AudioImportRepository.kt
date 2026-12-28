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

    /** 扫描目录并把音频导入到指定专辑：每 20 条一个事务，可取消且已提交批次保留。 */
    suspend fun importIntoAlbum(
        albumId: Long,
        files: List<ScannedAudio>,
        includeDuplicates: Boolean,
        onProgress: (ImportProgress) -> Unit
    ): ImportSummary
}
