package com.storybox.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.storybox.data.db.entity.AlbumEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {
    @Query("SELECT * FROM album ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM album WHERE id = :id")
    fun observeById(id: Long): Flow<AlbumEntity?>

    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun getById(id: Long): AlbumEntity?

    @Query("SELECT * FROM album WHERE name = :name ORDER BY id ASC LIMIT 1")
    suspend fun findByName(name: String): AlbumEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(album: AlbumEntity): Long

    @Update
    suspend fun update(album: AlbumEntity)

    @Query("UPDATE album SET cover_uri = :coverUri, updated_at = :now WHERE id = :albumId")
    suspend fun updateCover(albumId: Long, coverUri: String?, now: Long)

    @Query("DELETE FROM album WHERE id = :id")
    suspend fun deleteById(id: Long)
}
