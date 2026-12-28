package com.storybox.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "album", indices = [Index("updated_at")])
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "cover_uri") val coverUri: String? = null,
    val description: String = "",
    @ColumnInfo(name = "age_range") val ageRange: String = "",
    val tags: List<String> = emptyList(),
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
