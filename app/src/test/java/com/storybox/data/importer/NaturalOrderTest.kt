package com.storybox.data.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {

    @Test
    fun sortsChineseEpisodeNumbersNaturally() {
        val input = listOf("第10集.mp3", "第2集.mp3", "第1集.mp3", "第21集.mp3")
        val sorted = input.sortedWith(NaturalOrder)
        assertEquals(listOf("第1集.mp3", "第2集.mp3", "第10集.mp3", "第21集.mp3"), sorted)
    }

    @Test
    fun numericRunsAreComparedByValueNotLength() {
        assertTrue(NaturalOrder.compare("ep2.mp3", "ep10.mp3") < 0)
        assertTrue(NaturalOrder.compare("ep02.mp3", "ep10.mp3") < 0)
        assertTrue(NaturalOrder.compare("v1.10", "v1.2") > 0)
    }

    @Test
    fun isCaseInsensitiveForLetters() {
        assertTrue(NaturalOrder.compare("apple", "Banana") < 0)
        assertTrue(NaturalOrder.compare("banana", "Banana") > 0 || NaturalOrder.compare("banana", "Banana") < 0)
    }

    @Test
    fun shorterPrefixComesFirst() {
        assertTrue(NaturalOrder.compare("第1集", "第1集下") < 0)
        assertTrue(NaturalOrder.compare("a", "a1") < 0)
    }

    @Test
    fun equalStringsCompareEqual() {
        assertEquals(0, NaturalOrder.compare("第2集", "第2集"))
    }
}
