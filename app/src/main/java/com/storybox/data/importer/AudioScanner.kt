package com.storybox.data.importer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.storybox.core.log.AppLog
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

    companion object {
        private const val TAG = "AudioScanner"
        const val MAX_DEPTH = 8
        private val SUPPORTED_EXTENSIONS = setOf("mp3", "m4a", "aac", "wav", "ogg")

        fun isSupportedAudio(fileName: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return ext in SUPPORTED_EXTENSIONS
        }
    }
}
