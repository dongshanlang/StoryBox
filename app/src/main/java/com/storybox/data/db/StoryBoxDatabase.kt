package com.storybox.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.storybox.data.db.dao.AlbumDao
import com.storybox.data.db.dao.AppSettingDao
import com.storybox.data.db.dao.PlayRecordDao
import com.storybox.data.db.dao.TrackDao
import com.storybox.data.db.entity.AlbumEntity
import com.storybox.data.db.entity.AppSettingEntity
import com.storybox.data.db.entity.PlayRecordEntity
import com.storybox.data.db.entity.TrackEntity

@Database(
    entities = [
        AlbumEntity::class,
        TrackEntity::class,
        PlayRecordEntity::class,
        AppSettingEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class StoryBoxDatabase : RoomDatabase() {
    abstract fun albumDao(): AlbumDao
    abstract fun trackDao(): TrackDao
    abstract fun playRecordDao(): PlayRecordDao
    abstract fun settingDao(): AppSettingDao

    companion object {
        fun build(context: Context): StoryBoxDatabase =
            Room.databaseBuilder(context, StoryBoxDatabase::class.java, "storybox.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
