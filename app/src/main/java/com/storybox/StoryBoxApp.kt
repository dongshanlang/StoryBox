package com.storybox

import android.app.Application
import android.content.Context
import com.storybox.core.log.AppLog
import com.storybox.core.permission.PermissionChecker
import com.storybox.core.time.SystemTimeSource
import com.storybox.core.time.TimeSource
import com.storybox.data.db.StoryBoxDatabase
import com.storybox.data.file.AndroidSourceFileDeleter
import com.storybox.data.file.CoverStore
import com.storybox.data.file.SafPermissionStore
import com.storybox.data.importer.AndroidMediaMetadataProbe
import com.storybox.data.importer.AudioScanner
import com.storybox.data.importer.DuplicateResolver
import com.storybox.data.importer.SafImporter
import com.storybox.data.repository.AlbumRepositoryImpl
import com.storybox.data.repository.PlayRecordRepositoryImpl
import com.storybox.data.repository.SettingRepositoryImpl
import com.storybox.data.repository.TrackRepositoryImpl
import com.storybox.domain.repository.AlbumRepository
import com.storybox.domain.repository.AudioImportRepository
import com.storybox.domain.repository.PlayRecordRepository
import com.storybox.domain.repository.SettingRepository
import com.storybox.domain.repository.SourceFileDeleter
import com.storybox.domain.repository.TrackRepository
import com.storybox.domain.usecase.BuildAlbumProgressUseCase
import com.storybox.domain.usecase.DeleteAlbumUseCase
import com.storybox.domain.usecase.RemoveTrackUseCase
import com.storybox.playback.PlaybackConnection
import com.storybox.playback.PlaybackRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 手工依赖容器：Application 只负责接线，不承载业务逻辑。
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext
    val clock: TimeSource = SystemTimeSource
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: StoryBoxDatabase by lazy { StoryBoxDatabase.build(appContext) }

    val albumRepository: AlbumRepository by lazy { AlbumRepositoryImpl(database, clock) }
    val trackRepository: TrackRepository by lazy { TrackRepositoryImpl(database, clock) }
    val playRecordRepository: PlayRecordRepository by lazy { PlayRecordRepositoryImpl(database, clock) }
    val settingRepository: SettingRepository by lazy { SettingRepositoryImpl(database, clock) }

    val permissionStore: SafPermissionStore by lazy { SafPermissionStore(appContext) }
    val coverStore: CoverStore by lazy { CoverStore(appContext) }
    val sourceFileDeleter: SourceFileDeleter by lazy {
        AndroidSourceFileDeleter(appContext, permissionStore)
    }
    val permissionChecker: PermissionChecker by lazy { PermissionChecker(appContext) }
    val playbackRuntime: PlaybackRuntime = PlaybackRuntime()

    val audioImportRepository: AudioImportRepository by lazy {
        SafImporter(
            context = appContext,
            scanner = AudioScanner(appContext),
            probe = AndroidMediaMetadataProbe(appContext),
            duplicateResolver = DuplicateResolver(trackRepository),
            permissionStore = permissionStore,
            trackRepository = trackRepository,
            albumRepository = albumRepository,
            coverStore = coverStore,
            clock = clock
        )
    }

    val buildAlbumProgressUseCase: BuildAlbumProgressUseCase by lazy {
        BuildAlbumProgressUseCase(trackRepository, playRecordRepository)
    }
    val deleteAlbumUseCase: DeleteAlbumUseCase by lazy {
        DeleteAlbumUseCase(albumRepository, sourceFileDeleter)
    }
    val removeTrackUseCase: RemoveTrackUseCase by lazy {
        RemoveTrackUseCase(trackRepository, sourceFileDeleter)
    }

    val playbackConnection: PlaybackConnection by lazy {
        PlaybackConnection(
            context = appContext,
            playbackRuntime = playbackRuntime,
            albumRepository = albumRepository,
            trackRepository = trackRepository,
            playRecordRepository = playRecordRepository,
            settingRepository = settingRepository
        )
    }

    val versionName: String by lazy {
        try {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            AppLog.w(TAG, "read versionName failed", e)
            ""
        }
    }

    init {
        applicationScope.launch {
            try {
                settingRepository.initIfAbsent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "init default settings failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "AppContainer"
    }
}

class StoryBoxApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
