package com.storybox.data.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverPriorityTest {

    @Test
    fun recognizesCoverAndFolderImages() {
        assertTrue(AudioScanner.coverPriority("cover.jpg") != null)
        assertTrue(AudioScanner.coverPriority("cover.png") != null)
        assertTrue(AudioScanner.coverPriority("folder.jpg") != null)
        assertTrue(AudioScanner.coverPriority("folder.png") != null)
    }

    @Test
    fun isCaseInsensitive() {
        assertTrue(AudioScanner.coverPriority("Cover.JPG") != null)
        assertTrue(AudioScanner.coverPriority("FOLDER.webp") != null)
    }

    @Test
    fun coverBeatsFolder() {
        val cover = AudioScanner.coverPriority("cover.png")!!
        val folder = AudioScanner.coverPriority("folder.jpg")!!
        assertTrue(cover < folder)
    }

    @Test
    fun jpgBeatsPngWithinSamePrefix() {
        val jpg = AudioScanner.coverPriority("cover.jpg")!!
        val png = AudioScanner.coverPriority("cover.png")!!
        assertTrue(jpg < png)
    }

    @Test
    fun rejectsNonCoverFiles() {
        assertNull(AudioScanner.coverPriority("story.mp3"))
        assertNull(AudioScanner.coverPriority("cover.txt"))
        assertNull(AudioScanner.coverPriority("mycover.jpg"))
        assertNull(AudioScanner.coverPriority("cover"))
    }

    @Test
    fun extensionOrder() {
        val jpg = AudioScanner.coverPriority("folder.jpg")!!
        val webp = AudioScanner.coverPriority("folder.webp")!!
        assertTrue(jpg < webp)
    }
}