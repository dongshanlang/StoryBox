package com.storybox.domain.usecase

import com.storybox.domain.model.Track
import com.storybox.testing.FakeAlbumRepository
import com.storybox.testing.FakeSourceFileDeleter
import com.storybox.testing.FakeTrackRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteUseCasesTest {

    private fun track(id: Long, albumId: Long? = 1L) = Track(
        id = id,
        albumId = albumId,
        title = "第${id}集",
        fileUri = "content://tree/doc/$id",
        fileName = "第${id}集.mp3"
    )

    @Test
    fun deleteAlbum_default_removesAlbumOnlyAndKeepsSourceFiles() = runTest {
        val tracks = listOf(track(1), track(2))
        val albumRepo = FakeAlbumRepository(tracksToRemove = tracks)
        val deleter = FakeSourceFileDeleter()
        val useCase = DeleteAlbumUseCase(albumRepo, deleter)

        val outcome = useCase(albumId = 1L, deleteTracks = false, deleteSourceFiles = false)

        assertEquals(1, albumRepo.deleteAlbumCalls)
        assertEquals(false, albumRepo.lastDeleteTracksFlag)
        assertTrue(deleter.requested.isEmpty())
        assertEquals(DeleteOutcome(removedTracks = 0), outcome)
    }

    @Test
    fun deleteAlbum_deleteTracksWithoutSource_doesNotTouchFiles() = runTest {
        val tracks = listOf(track(1), track(2), track(3))
        val albumRepo = FakeAlbumRepository(tracksToRemove = tracks)
        val deleter = FakeSourceFileDeleter()
        val useCase = DeleteAlbumUseCase(albumRepo, deleter)

        val outcome = useCase(albumId = 1L, deleteTracks = true, deleteSourceFiles = false)

        assertEquals(true, albumRepo.lastDeleteTracksFlag)
        assertTrue(deleter.requested.isEmpty())
        assertEquals(DeleteOutcome(removedTracks = 3), outcome)
    }

    @Test
    fun deleteAlbum_sourceDeletionFlagWithoutDeleteTracks_isIgnored() = runTest {
        val tracks = listOf(track(1))
        val albumRepo = FakeAlbumRepository(tracksToRemove = tracks)
        val deleter = FakeSourceFileDeleter()
        val useCase = DeleteAlbumUseCase(albumRepo, deleter)

        val outcome = useCase(albumId = 1L, deleteTracks = false, deleteSourceFiles = true)

        assertTrue(deleter.requested.isEmpty())
        assertEquals(DeleteOutcome(removedTracks = 0), outcome)
    }

    @Test
    fun deleteAlbum_deleteTracksAndSource_deletesEachFileAndCountsFailures() = runTest {
        val tracks = listOf(track(1), track(2), track(3))
        val albumRepo = FakeAlbumRepository(tracksToRemove = tracks)
        val deleter = FakeSourceFileDeleter(
            results = mapOf(
                "content://tree/doc/2" to false
            )
        )
        val useCase = DeleteAlbumUseCase(albumRepo, deleter)

        val outcome = useCase(albumId = 1L, deleteTracks = true, deleteSourceFiles = true)

        assertEquals(listOf("content://tree/doc/1", "content://tree/doc/2", "content://tree/doc/3"), deleter.requested)
        assertEquals(
            DeleteOutcome(removedTracks = 3, deletedSourceFiles = 2, failedSourceDeletes = 1),
            outcome
        )
    }

    @Test
    fun deleteAlbum_noTracksRemoved_returnsZeroOutcome() = runTest {
        val albumRepo = FakeAlbumRepository(tracksToRemove = emptyList())
        val deleter = FakeSourceFileDeleter()
        val useCase = DeleteAlbumUseCase(albumRepo, deleter)

        val outcome = useCase(albumId = 1L, deleteTracks = true, deleteSourceFiles = true)

        assertTrue(deleter.requested.isEmpty())
        assertEquals(DeleteOutcome(), outcome)
    }

    @Test
    fun removeTrack_default_removesRowOnly() = runTest {
        val trackRepo = FakeTrackRepository(listOf(track(1), track(2)))
        val deleter = FakeSourceFileDeleter()
        val useCase = RemoveTrackUseCase(trackRepo, deleter)

        val outcome = useCase(trackId = 1L, deleteSourceFile = false)

        assertEquals(listOf(1L), trackRepo.deletedIds)
        assertTrue(deleter.requested.isEmpty())
        assertEquals(DeleteOutcome(removedTracks = 1), outcome)
        assertNull(trackRepo.tracks.firstOrNull { it.id == 1L })
        assertEquals(1, trackRepo.tracks.size)
    }

    @Test
    fun removeTrack_unknownTrack_returnsEmptyOutcome() = runTest {
        val trackRepo = FakeTrackRepository(listOf(track(1)))
        val deleter = FakeSourceFileDeleter()
        val useCase = RemoveTrackUseCase(trackRepo, deleter)

        val outcome = useCase(trackId = 999L, deleteSourceFile = true)

        assertTrue(trackRepo.deletedIds.isEmpty())
        assertTrue(deleter.requested.isEmpty())
        assertEquals(DeleteOutcome(), outcome)
    }

    @Test
    fun removeTrack_withSourceDeletion_success() = runTest {
        val trackRepo = FakeTrackRepository(listOf(track(5)))
        val deleter = FakeSourceFileDeleter(results = mapOf("content://tree/doc/5" to true))
        val useCase = RemoveTrackUseCase(trackRepo, deleter)

        val outcome = useCase(trackId = 5L, deleteSourceFile = true)

        assertEquals(listOf(5L), trackRepo.deletedIds)
        assertEquals(listOf("content://tree/doc/5"), deleter.requested)
        assertEquals(DeleteOutcome(removedTracks = 1, deletedSourceFiles = 1, failedSourceDeletes = 0), outcome)
    }

    @Test
    fun removeTrack_withSourceDeletion_failureReported() = runTest {
        val trackRepo = FakeTrackRepository(listOf(track(6)))
        val deleter = FakeSourceFileDeleter(results = mapOf("content://tree/doc/6" to false))
        val useCase = RemoveTrackUseCase(trackRepo, deleter)

        val outcome = useCase(trackId = 6L, deleteSourceFile = true)

        assertEquals(listOf(6L), trackRepo.deletedIds)
        assertEquals(DeleteOutcome(removedTracks = 1, deletedSourceFiles = 0, failedSourceDeletes = 1), outcome)
        assertFalse(trackRepo.tracks.any { it.id == 6L })
    }
}
