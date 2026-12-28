package com.storybox.ui.navigation

import android.content.Intent
import android.provider.Settings as SystemSettings
import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.storybox.AppContainer
import com.storybox.R
import com.storybox.core.log.AppLog
import com.storybox.ui.album.AlbumDetailEvent
import com.storybox.ui.album.AlbumDetailScreen
import com.storybox.ui.album.AlbumDetailViewModel
import com.storybox.ui.album.AlbumEditEvent
import com.storybox.ui.album.AlbumEditScreen
import com.storybox.ui.album.AlbumEditViewModel
import com.storybox.ui.component.MiniPlayerBar
import com.storybox.ui.component.MiniPlayerEvent
import com.storybox.ui.home.HomeEvent
import com.storybox.ui.home.HomeScreen
import com.storybox.ui.home.HomeViewModel
import com.storybox.ui.importflow.ImportEvent
import com.storybox.ui.importflow.ImportScreen
import com.storybox.ui.importflow.ImportViewModel
import com.storybox.ui.parentlock.ParentLockDialog
import com.storybox.ui.parentlock.ParentLockViewModel
import com.storybox.ui.player.PlayerEvent
import com.storybox.ui.player.PlayerScreen
import com.storybox.ui.player.PlayerViewModel
import com.storybox.ui.settings.SettingsEvent
import com.storybox.ui.settings.SettingsScreen
import com.storybox.ui.settings.SettingsViewModel
import com.storybox.ui.storyBoxViewModel

object Routes {
    const val HOME = "home"
    const val ALBUM_DETAIL = "album/{albumId}"
    const val ALBUM_EDIT = "album/{albumId}/edit"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val IMPORT = "import"

    fun albumDetail(albumId: Long): String = "album/$albumId"
    fun albumEdit(albumId: Long): String = "album/$albumId/edit"
}

private const val TAG = "StoryBoxNavHost"

@Composable
fun StoryBoxNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val parentLockViewModel: ParentLockViewModel = storyBoxViewModel(key = "parent_lock") {
        ParentLockViewModel(it.settingRepository, it.clock)
    }
    val parentLockState by parentLockViewModel.state.collectAsStateWithLifecycle()
    val guard: (suspend () -> Unit) -> Unit = { action -> parentLockViewModel.guard(action) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val playbackState by container.playbackConnection.state.collectAsStateWithLifecycle()
    val showMiniPlayer = currentRoute != null &&
        currentRoute != Routes.PLAYER &&
        playbackState.trackId != null

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showMiniPlayer) {
                MiniPlayerBar(
                    state = playbackState,
                    onEvent = { event ->
                        when (event) {
                            MiniPlayerEvent.TogglePlayPause -> container.playbackConnection.togglePlayPause()
                            MiniPlayerEvent.Next -> container.playbackConnection.next()
                            MiniPlayerEvent.OpenPlayer -> navController.navigate(Routes.PLAYER) {
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            composable(Routes.HOME) {
                val viewModel: HomeViewModel = storyBoxViewModel { HomeViewModel(it) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                HomeScreen(
                    state = state,
                    onEvent = { event ->
                        when (event) {
                            is HomeEvent.OpenAlbum -> navController.navigate(Routes.albumDetail(event.albumId))
                            is HomeEvent.OpenAlbumEdit -> guard {
                                navController.navigate(Routes.albumEdit(event.albumId))
                            }
                            HomeEvent.OpenImport -> guard {
                                navController.navigate(Routes.IMPORT)
                            }
                            HomeEvent.OpenSettings -> guard {
                                navController.navigate(Routes.SETTINGS)
                            }
                            HomeEvent.PlayGlobalContinue -> {
                                viewModel.onEvent(event)
                                if (state.globalContinue != null) {
                                    navController.navigate(Routes.PLAYER) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                            else -> viewModel.onEvent(event)
                        }
                    }
                )
            }

            composable(
                route = Routes.ALBUM_DETAIL,
                arguments = listOf(navArgument("albumId") { type = NavType.LongType })
            ) { entry ->
                val albumId = entry.arguments?.getLong("albumId") ?: 0L
                val viewModel: AlbumDetailViewModel = storyBoxViewModel(key = "album_detail_$albumId") {
                    AlbumDetailViewModel(albumId, it)
                }
                val state by viewModel.state.collectAsStateWithLifecycle()
                AlbumDetailScreen(
                    state = state,
                    onEvent = { event ->
                        when (event) {
                            AlbumDetailEvent.Back -> navController.popBackStack()
                            AlbumDetailEvent.EditAlbum -> guard {
                                navController.navigate(Routes.albumEdit(albumId))
                            }
                            AlbumDetailEvent.PlayAllOrContinue -> {
                                viewModel.onEvent(event)
                                if (state.tracks.isNotEmpty()) {
                                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                                }
                            }
                            is AlbumDetailEvent.PlayTrack -> {
                                val row = state.tracks.firstOrNull { it.trackId == event.trackId }
                                viewModel.onEvent(event)
                                if (row != null && !row.unavailable) {
                                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                                }
                            }
                            is AlbumDetailEvent.TrackLongPress -> guard { viewModel.onEvent(event) }
                            else -> viewModel.onEvent(event)
                        }
                    }
                )
            }

            composable(
                route = Routes.ALBUM_EDIT,
                arguments = listOf(navArgument("albumId") { type = NavType.LongType })
            ) { entry ->
                val albumId = entry.arguments?.getLong("albumId") ?: 0L
                val viewModel: AlbumEditViewModel = storyBoxViewModel(key = "album_edit_$albumId") {
                    AlbumEditViewModel(albumId.takeIf { id -> id > 0L }, it)
                }
                val state by viewModel.state.collectAsStateWithLifecycle()
                val context = LocalContext.current
                val resources = LocalResources.current
                LaunchedEffect(state.done, state.deleteOutcome, resources) {
                    if (!state.done) return@LaunchedEffect
                    val outcome = state.deleteOutcome
                    val message = when {
                        outcome == null -> resources.getString(R.string.album_edit_saved)
                        outcome.failedSourceDeletes > 0 -> resources.getString(
                            R.string.album_delete_source_failed,
                            outcome.failedSourceDeletes
                        )
                        outcome.removedTracks > 0 -> resources.getString(
                            R.string.album_delete_done_tracks,
                            outcome.removedTracks
                        )
                        else -> resources.getString(R.string.album_delete_done)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    if (outcome != null) {
                        navController.popBackStack(Routes.HOME, inclusive = false)
                    } else {
                        navController.popBackStack()
                    }
                }
                AlbumEditScreen(
                    state = state,
                    onEvent = { event ->
                        if (event == AlbumEditEvent.Back) {
                            navController.popBackStack()
                        } else {
                            viewModel.onEvent(event)
                        }
                    }
                )
            }

            composable(Routes.PLAYER) {
                val viewModel: PlayerViewModel = storyBoxViewModel { PlayerViewModel(it) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                PlayerScreen(
                    state = state,
                    onEvent = { event ->
                        when (event) {
                            PlayerEvent.Back -> navController.popBackStack()
                            PlayerEvent.OpenAlbum -> {
                                val albumId = state.playback.albumId
                                if (albumId != null) {
                                    navController.navigate(Routes.albumDetail(albumId)) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                            else -> viewModel.onEvent(event)
                        }
                    }
                )
            }

            composable(Routes.SETTINGS) {
                val viewModel: SettingsViewModel = storyBoxViewModel { SettingsViewModel(it) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                val context = LocalContext.current
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    viewModel.onEvent(SettingsEvent.RefreshNotification)
                }
                SettingsScreen(
                    state = state,
                    onEvent = { event ->
                        when (event) {
                            SettingsEvent.Back -> navController.popBackStack()
                            SettingsEvent.OpenNotificationSettings -> {
                                try {
                                    val intent = Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    AppLog.w(TAG, "open notification settings failed", e)
                                }
                            }
                            else -> viewModel.onEvent(event)
                        }
                    }
                )
            }

            composable(Routes.IMPORT) {
                val viewModel: ImportViewModel = storyBoxViewModel { ImportViewModel(it) }
                val state by viewModel.state.collectAsStateWithLifecycle()
                ImportScreen(
                    state = state,
                    onEvent = { event ->
                        when (event) {
                            ImportEvent.Back -> navController.popBackStack()
                            ImportEvent.BackHome -> navController.popBackStack(Routes.HOME, inclusive = false)
                            else -> viewModel.onEvent(event)
                        }
                    }
                )
            }
        }
    }

    ParentLockDialog(
        state = parentLockState,
        onEvent = parentLockViewModel::onEvent
    )
}
