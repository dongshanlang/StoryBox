package com.storybox.data.importer

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface ProbeResult {
    data class Ok(
        val durationMs: Long,
        val metaTitle: String?,
        val coverBytes: ByteArray?
    ) : ProbeResult

    data class Failed(val reason: String) : ProbeResult
}

interface MediaMetadataProbe {
    suspend fun probe(uri: Uri): ProbeResult
}

class AndroidMediaMetadataProbe(private val context: Context) : MediaMetadataProbe {
    override suspend fun probe(uri: Uri): ProbeResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.trim()
                ?.toLongOrNull() ?: 0L
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val embeddedPicture = retriever.embeddedPicture
            if (duration <= 0L) {
                ProbeResult.Failed("无法解析时长")
            } else {
                ProbeResult.Ok(
                    durationMs = duration,
                    metaTitle = title,
                    coverBytes = embeddedPicture
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ProbeResult.Failed(t.message ?: "解析失败")
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                // 忽略释放异常
            }
        }
    }
}
