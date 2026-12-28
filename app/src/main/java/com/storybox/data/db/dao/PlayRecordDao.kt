package com.storybox.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.storybox.data.db.entity.PlayRecordEntity
import com.storybox.domain.model.AlbumProgressRow
import kotlinx.coroutines.flow.Flow

@Dao
interface PlayRecordDao {
    @Query("SELECT * FROM play_record")
    fun observeAll(): Flow<List<PlayRecordEntity>>

    @Query("SELECT * FROM play_record WHERE track_id = :trackId")
    suspend fun getByTrack(trackId: Long): PlayRecordEntity?

    @Query(
        "SELECT p.* FROM play_record p INNER JOIN track t ON t.id = p.track_id " +
            "WHERE t.album_id = :albumId ORDER BY p.updated_at DESC"
    )
    suspend fun getByAlbumOnce(albumId: Long): List<PlayRecordEntity>

    @Query(
        "SELECT p.* FROM play_record p INNER JOIN track t ON t.id = p.track_id " +
            "WHERE t.album_id = :albumId"
    )
    fun observeByAlbum(albumId: Long): Flow<List<PlayRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: PlayRecordEntity)

    @Query("SELECT * FROM play_record ORDER BY updated_at DESC LIMIT 1")
    fun observeLatestGlobal(): Flow<PlayRecordEntity?>

    @Query(
        """
        SELECT p.* FROM play_record p
        INNER JOIN track t ON t.id = p.track_id
        WHERE t.album_id = :albumId
        ORDER BY p.updated_at DESC LIMIT 1
        """
    )
    suspend fun getLatestByAlbum(albumId: Long): PlayRecordEntity?

    @Query(
        """
        SELECT
            t.album_id                                   AS albumId,
            COUNT(DISTINCT t.id)                         AS totalCount,
            COALESCE(SUM(CASE WHEN t.duration_ms IS NULL THEN 1 ELSE 0 END), 0) AS unknownDurationCount,
            COALESCE(SUM(CASE WHEN p.is_completed = 1 THEN 1 ELSE 0 END), 0) AS completedCount,
            COALESCE(SUM(CASE WHEN p.is_completed = 1 THEN t.duration_ms ELSE 0 END), 0) AS completedDurationMs,
            COALESCE(SUM(t.duration_ms), 0)              AS totalDurationMs
        FROM track t
        LEFT JOIN play_record p ON p.track_id = t.id
        WHERE t.album_id = :albumId
        GROUP BY t.album_id
        """
    )
    suspend fun countAlbumProgress(albumId: Long): AlbumProgressRow?

    @Query("DELETE FROM play_record WHERE track_id = :trackId")
    suspend fun deleteByTrack(trackId: Long)
}
