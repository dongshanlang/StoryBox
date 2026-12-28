package com.storybox.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_setting")
data class AppSettingEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "playback_speed") val playbackSpeed: Float = 1.0f,
    @ColumnInfo(name = "default_sleep_timer") val defaultSleepTimer: String = "OFF",
    @ColumnInfo(name = "parent_lock_enabled") val parentLockEnabled: Boolean = true,
    @ColumnInfo(name = "sleep_timer_deadline") val sleepTimerDeadline: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
