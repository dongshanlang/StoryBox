package com.storybox.data.importer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.storybox.core.log.AppLog
import com.storybox.domain.repository.DirectoryAudio
import com.storybox.domain.repository.DirectoryScanOutcome
import com.storybox.domain.repository.ScannedAudio
import com.storybox.domain.repository.ScanOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 通过 SAF tree URI 递归扫描支持的音频文件（mp3/m4a/aac/wav/ogg），
 * 最大深度 8，单目录失败跳过并计数，结果按自然序排序。
 */
class AudioScanner(private val context: Context) {

    suspend fun scan(treeUri: Uri): ScanOutcome = withContext(Dispatchers.IO) {
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "open tree uri failed", e)
            null
        } ?: return@withContext ScanOutcome()

        val files = mutableListOf<ScannedAudio>()
        var skippedDirs = 0

        suspend fun traverse(dir: DocumentFile, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > MAX_DEPTH) return
            val children = try {
                dir.listFiles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w(TAG, "listFiles failed at depth=$depth", e)
                skippedDirs++
                return
            }
            for (child in children) {
                currentCoroutineContext().ensureActive()
                try {
                    if (child.isDirectory) {
                        if (depth < MAX_DEPTH) traverse(child, depth + 1)
                    } else if (child.isFile) {
                        val name = child.name ?: continue
                        if (!isSupportedAudio(name)) continue
                        files += ScannedAudio(
                            uri = child.uri.toString(),
                            displayName = name,
                            size = child.length(),
                            lastModified = child.lastModified()
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w(TAG, "read child entry failed", e)
                    skippedDirs++
                }
            }
        }

        traverse(root, 0)
        ScanOutcome(
            files = files.sortedWith(compareBy(NaturalOrder) { it.displayName }),
            skippedDirs = skippedDirs
        )
    }

    /**
     * 按目录结构扫描：递归遍历，每个“直接含音频文件的目录”（含多层嵌套）都生成一个 group，
     * 目录名作为故事集名称。选定根目录下直接散落的音频文件同样用根目录名建一个 group 收录。
     */
    suspend fun scanDirectories(treeUri: Uri): DirectoryScanOutcome = withContext(Dispatchers.IO) {
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "open tree uri failed", e)
            null
        } ?: return@withContext DirectoryScanOutcome()

        val groups = mutableListOf<DirectoryAudio>()
        var skippedDirs = 0

        suspend fun traverse(dir: DocumentFile, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > MAX_DEPTH) return
            val children = try {
                dir.listFiles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w(TAG, "listFiles failed at depth=$depth", e)
                skippedDirs++
                return
            }
            val ownAudio = mutableListOf<ScannedAudio>()
            val subdirs = mutableListOf<DocumentFile>()
            var bestCover: Pair<Int, String>? = null
            for (child in children) {
                currentCoroutineContext().ensureActive()
                try {
                    if (child.isDirectory) {
                        subdirs += child
                    } else if (child.isFile) {
                        val name = child.name ?: continue
                        if (isSupportedAudio(name)) {
                            ownAudio += ScannedAudio(
                                uri = child.uri.toString(),
                                displayName = name,
                                size = child.length(),
                                lastModified = child.lastModified()
                            )
                        } else {
                            coverPriority(name)?.let { p ->
                                if (bestCover == null || p < bestCover!!.first) {
                                    bestCover = p to child.uri.toString()
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w(TAG, "read child entry failed", e)
                    skippedDirs++
                }
            }
            if (ownAudio.isNotEmpty() || bestCover != null) {
                groups += DirectoryAudio(
                    albumName = dir.name?.takeIf { it.isNotBlank() } ?: DEFAULT_ALBUM_NAME,
                    files = ownAudio.sortedWith(compareBy(NaturalOrder) { it.displayName }),
                    coverUri = bestCover?.second
                )
            }
            if (depth < MAX_DEPTH) {
                for (sub in subdirs) {
                    traverse(sub, depth + 1)
                }
            }
        }

        traverse(root, 0)
        DirectoryScanOutcome(groups = groups, skippedDirs = skippedDirs)
    }

    companion object {
        private const val DEFAULT_ALBUM_NAME = "未命名目录"
        private const val TAG = "AudioScanner"
        const val MAX_DEPTH = 8
        private val SUPPORTED_EXTENSIONS = setOf("mp3", "m4a", "aac", "wav", "ogg")
        private val COVER_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp")

        fun isSupportedAudio(fileName: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return ext in SUPPORTED_EXTENSIONS
        }

        /**
         * 判断是否为目录内封面图，返回优先级数字（越小越优先）。
         * 规则：文件名（不含扩展名）以 cover 或 folder 开头（忽略大小写），扩展名为图片格式。
         * 优先级：cover.* > folder.*；同前缀下 jpg > jpeg > png > webp。
         * 非封面图返回 null。
         */
        fun coverPriority(fileName: String): Int? {
            val dot = fileName.lastIndexOf('.')
            if (dot <= 0) return null
            val stem = fileName.substring(0, dot).lowercase()
            val ext = fileName.substring(dot + 1).lowercase()
            val extRank = COVER_EXTENSIONS.indexOf(ext)
            if (extRank < 0) return null
            return when (stem) {
                "cover" -> extRank
                "folder" -> extRank + COVER_EXTENSIONS.size
                else -> null
            }
        }
    }
}
