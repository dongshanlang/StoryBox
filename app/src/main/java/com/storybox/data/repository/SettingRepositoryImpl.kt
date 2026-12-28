package com.storybox.data.repository

import com.storybox.core.time.TimeSource
import com.storybox.data.db.StoryBoxDatabase
import com.storybox.data.db.entity.AppSettingEntity
import com.storybox.domain.model.AppSetting
import com.storybox.domain.repository.SettingRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SettingRepositoryImpl(
    private val db: StoryBoxDatabase,
    private val clock: TimeSource
) : SettingRepository {
    private val dao = db.settingDao()

    override fun observe(): Flow<AppSetting?> =
        dao.observe().map { it?.toDomain() }

    override suspend fun get(): AppSetting {
        initIfAbsent()
        return (dao.get() ?: defaultEntity()).toDomain()
    }

    override suspend fun initIfAbsent() {
        dao.insertIfAbsent(AppSettingEntity(updatedAt = clock.now()))
    }

    private fun defaultEntity() = AppSettingEntity(updatedAt = clock.now())

    private suspend fun currentEntity(): AppSettingEntity {
        initIfAbsent()
        return dao.get() ?: defaultEntity()
    }

    override suspend fun updateSpeed(speed: Float) {
        val current = currentEntity()
        dao.update(current.copy(playbackSpeed = speed, updatedAt = clock.now()))
    }

    override suspend fun updateDefaultSleepTimer(option: String) {
        val current = currentEntity()
        dao.update(current.copy(defaultSleepTimer = option, updatedAt = clock.now()))
    }

    override suspend fun updateParentLockEnabled(enabled: Boolean) {
        val current = currentEntity()
        dao.update(current.copy(parentLockEnabled = enabled, updatedAt = clock.now()))
    }

    override suspend fun updateSleepTimerDeadline(deadline: Long?) {
        val current = currentEntity()
        dao.update(current.copy(sleepTimerDeadline = deadline, updatedAt = clock.now()))
    }
}
