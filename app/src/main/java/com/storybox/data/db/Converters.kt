package com.storybox.data.db

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromTags(tags: List<String>): String =
        tags.map { it.replace(SEPARATOR, " ") }.filter { it.isNotBlank() }.joinToString(SEPARATOR)

    @TypeConverter
    fun toTags(value: String): List<String> =
        if (value.isBlank()) emptyList() else value.split(SEPARATOR).filter { it.isNotBlank() }

    companion object {
        private const val SEPARATOR = "\u001F"
    }
}
