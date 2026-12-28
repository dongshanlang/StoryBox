package com.storybox.data.file

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.storybox.core.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 封面文件统一存放在应用私有目录 files/covers/，数据库只存 file:// URI。
 */
class CoverStore(private val context: Context) {

    private val coversDir: File
        get() = File(context.filesDir, COVERS_DIR).apply { if (!exists()) mkdirs() }

    fun coverFile(albumId: Long): File = File(coversDir, "album_$albumId.jpg")

    suspend fun saveEmbeddedCover(albumId: Long, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        try {
            val file = coverFile(albumId)
            file.outputStream().use { it.write(bytes) }
            Uri.fromFile(file).toString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "save embedded cover failed for albumId=$albumId", e)
            null
        }
    }

    /**
     * 从相册选中的图片（content://）复制并压缩到 files/covers/album_{id}.jpg，返回 file:// URI。
     */
    suspend fun copyImageToCover(albumId: Long, source: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val bitmap = decodeScaled(source, MAX_SIZE) ?: return@withContext null
            val file = coverFile(albumId)
            val ok = try {
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }
            } finally {
                bitmap.recycle()
            }
            if (ok) Uri.fromFile(file).toString() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "copy cover image failed for albumId=$albumId", e)
            null
        }
    }

    fun deleteCover(albumId: Long) {
        try {
            val file = coverFile(albumId)
            if (file.exists()) file.delete()
        } catch (e: Exception) {
            AppLog.w(TAG, "delete cover failed for albumId=$albumId", e)
        }
    }

    private fun decodeScaled(source: Uri, maxSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(source)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(source)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }
    }

    companion object {
        private const val TAG = "CoverStore"
        private const val COVERS_DIR = "covers"
        private const val MAX_SIZE = 1024
        private const val JPEG_QUALITY = 85
    }
}
