package com.storybox.data.importer

import com.storybox.domain.model.Track
import com.storybox.domain.repository.ScannedAudio
import com.storybox.testing.FakeTrackRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicateResolverTest {

    private fun track(id: Long, albumId: Long, uri: String, name: String, size: Long) = Track(
        id = id,
        albumId = albumId,
        title = name,
        fileUri = uri,
        fileName = name,
        fileSize = size
    )

    private val repository = FakeTrackRepository(
        listOf(
            track(1, albumId = 1, uri = "content://docs/a", name = "a.mp3", size = 100),
            track(2, albumId = 2, uri = "content://docs/b", name = "b.mp3", size = 200)
        )
    )
    private val resolver = DuplicateResolver(repository)

    @Test
    fun sameUriInSameAlbum_isSameUri() = runTest {
        val ref = ScannedAudio(uri = "content://docs/a", displayName = "renamed.mp3", size = 999, lastModified = 0)
        assertEquals(DuplicateState.SAME_URI, resolver.resolve(albumId = 1, ref = ref))
    }

    @Test
    fun sameNameAndSizeInSameAlbum_isSameNameAndSize() = runTest {
        val ref = ScannedAudio(uri = "content://docs/other", displayName = "a.mp3", size = 100, lastModified = 0)
        assertEquals(DuplicateState.SAME_NAME_AND_SIZE, resolver.resolve(albumId = 1, ref = ref))
    }

    @Test
    fun sameNameDifferentSize_isNone() = runTest {
        val ref = ScannedAudio(uri = "content://docs/other", displayName = "a.mp3", size = 101, lastModified = 0)
        assertEquals(DuplicateState.NONE, resolver.resolve(albumId = 1, ref = ref))
    }

    @Test
    fun trackInOtherAlbum_doesNotCountAsDuplicate() = runTest {
        val ref = ScannedAudio(uri = "content://docs/b", displayName = "b.mp3", size = 200, lastModified = 0)
        assertEquals(DuplicateState.NONE, resolver.resolve(albumId = 1, ref = ref))
    }

    @Test
    fun unknownUriAndName_isNone() = runTest {
        val ref = ScannedAudio(uri = "content://docs/c", displayName = "c.mp3", size = 300, lastModified = 0)
        assertEquals(DuplicateState.NONE, resolver.resolve(albumId = 1, ref = ref))
    }
}
