package com.storybox.data.repository

import com.storybox.data.db.entity.AlbumEntity
import com.storybox.data.db.entity.AppSettingEntity
import com.storybox.data.db.entity.PlayRecordEntity
import com.storybox.data.db.entity.TrackEntity
import com.storybox.domain.model.Album
import com.storybox.domain.model.AppSetting
import com.storybox.domain.model.PlayRecord
import com.storybox.domain.model.Track

fun AlbumEntity.toDomain(): Album = Album(
    id = id, name = name, coverUri = coverUri, description = description,
    ageRange = ageRange, tags = tags, createdAt = createdAt, updatedAt = updatedAt
)

fun Album.toEntity(): AlbumEntity = AlbumEntity(
    id = id, name = name, coverUri = coverUri, description = description,
    ageRange = ageRange, tags = tags, createdAt = createdAt, updatedAt = updatedAt
)

fun TrackEntity.toDomain(): Track = Track(
    id = id, albumId = albumId, title = title, fileUri = fileUri, fileName = fileName,
    durationMs = durationMs, sortIndex = sortIndex, fileSize = fileSize,
    lastModified = lastModified, createdAt = createdAt, updatedAt = updatedAt
)

fun Track.toEntity(): TrackEntity = TrackEntity(
    id = id, albumId = albumId, title = title, fileUri = fileUri, fileName = fileName,
    durationMs = durationMs, sortIndex = sortIndex, fileSize = fileSize,
    lastModified = lastModified, createdAt = createdAt, updatedAt = updatedAt
)

fun PlayRecordEntity.toDomain(): PlayRecord = PlayRecord(
    id = id, trackId = trackId, positionMs = positionMs, durationMs = durationMs,
    isCompleted = isCompleted, updatedAt = updatedAt
)

fun AppSettingEntity.toDomain(): AppSetting = AppSetting(
    playbackSpeed = playbackSpeed, defaultSleepTimer = defaultSleepTimer,
    parentLockEnabled = parentLockEnabled, sleepTimerDeadline = sleepTimerDeadline,
    updatedAt = updatedAt
)
