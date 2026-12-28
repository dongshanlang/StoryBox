package com.storybox.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.storybox.data.db.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM track ORDER BY created_at ASC, id ASC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track WHERE album_id = :albumId ORDER BY sort_index ASC, id ASC")
    fun observeByAlbum(albumId: Long): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track WHERE album_id = :albumId ORDER BY sort_index ASC, id ASC")
    suspend fun getByAlbumOnce(albumId: Long): List<TrackEntity>

    @Query("SELECT * FROM track WHERE id = :id")
    suspend fun getById(id: Long): TrackEntity?

    @Query("SELECT * FROM track WHERE album_id = :albumId AND file_uri = :uri LIMIT 1")
    suspend fun findByUri(albumId: Long, uri: String): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<TrackEntity>): List<Long>

    @Update
    suspend fun update(entity: TrackEntity)

    @Query("UPDATE track SET title = :title, updated_at = :now WHERE id = :id")
    suspend fun rename(id: Long, title: String, now: Long)

    @Query("UPDATE track SET sort_index = :index, updated_at = :now WHERE id = :id")
    suspend fun updateSortIndex(id: Long, index: Int, now: Long)

    @Query("DELETE FROM track WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM track WHERE album_id = :albumId")
    suspend fun deleteByAlbum(albumId: Long)

    @Query("SELECT COALESCE(MAX(sort_index), -1) FROM track WHERE album_id = :albumId")
    suspend fun maxSortIndex(albumId: Long): Int

    @Query("SELECT COUNT(*) FROM track WHERE album_id = :albumId")
    suspend fun countByAlbum(albumId: Long): Int

    @Query("SELECT * FROM track WHERE album_id IS NULL ORDER BY created_at ASC, id ASC")
    fun observeUnassigned(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track WHERE album_id IS NULL ORDER BY created_at ASC, id ASC")
    suspend fun getUnassignedOnce(): List<TrackEntity>

    @Query("UPDATE track SET album_id = :albumId, sort_index = :sortIndex, updated_at = :now WHERE id = :id")
    suspend fun assignToAlbum(id: Long, albumId: Long?, sortIndex: Int, now: Long)
}
