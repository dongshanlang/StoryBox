package com.storybox.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.storybox.data.db.entity.AppSettingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AppSettingDao {
    @Query("SELECT * FROM app_setting WHERE id = 1")
    fun observe(): Flow<AppSettingEntity?>

    @Query("SELECT * FROM app_setting WHERE id = 1")
    suspend fun get(): AppSettingEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: AppSettingEntity): Long

    @Update
    suspend fun update(entity: AppSettingEntity)
}
