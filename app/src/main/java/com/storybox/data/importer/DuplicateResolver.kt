package com.storybox.data.importer

import com.storybox.domain.repository.ScannedAudio
import com.storybox.domain.repository.TrackRepository

enum class DuplicateState { NONE, SAME_URI, SAME_NAME_AND_SIZE }

/**
 * 导入去重：
 * - 同专辑内相同 URI → 静默跳过；
 * - 同名同大小 → 默认跳过，可显式“仍然导入”。
 */
class DuplicateResolver(private val trackRepository: TrackRepository) {

    suspend fun resolve(albumId: Long, ref: ScannedAudio): DuplicateState {
        if (trackRepository.findByUri(albumId, ref.uri) != null) {
            return DuplicateState.SAME_URI
        }
        val sameNameAndSize = trackRepository.getByAlbumOnce(albumId).any {
            it.fileName == ref.displayName && it.fileSize == ref.size
        }
        return if (sameNameAndSize) DuplicateState.SAME_NAME_AND_SIZE else DuplicateState.NONE
    }
}
