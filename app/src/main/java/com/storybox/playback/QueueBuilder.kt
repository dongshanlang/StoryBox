package com.storybox.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.storybox.domain.model.Track

/**
 * 播放队列只包含单个专辑；mediaId 固定为 track.id 的字符串形式。
 * 专辑元信息（albumId / 封面 / 已知时长）通过 MediaMetadata.extras 带给 UI 状态层。
 */
object QueueBuilder {
    const val EXTRA_ALBUM_ID = "com.storybox.extra.ALBUM_ID"
    const val EXTRA_COVER_URI = "com.storybox.extra.COVER_URI"
    const val EXTRA_DURATION_MS = "com.storybox.extra.DURATION_MS"

    fun build(
        albumId: Long?,
        albumTitle: String?,
        coverUri: String?,
        tracks: List<Track>
    ): List<MediaItem> = tracks.map { track ->
        val extras = Bundle().apply {
            if (albumId != null) putLong(EXTRA_ALBUM_ID, albumId)
            if (coverUri != null) putString(EXTRA_COVER_URI, coverUri)
            putLong(EXTRA_DURATION_MS, track.durationMs ?: 0L)
        }
        MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(Uri.parse(track.fileUri))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setAlbumTitle(albumTitle)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
