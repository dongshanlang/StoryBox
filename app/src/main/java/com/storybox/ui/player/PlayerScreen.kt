package com.storybox.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.storybox.R
import com.storybox.playback.SleepTimerOption
import com.storybox.playback.SleepTimerState
import com.storybox.ui.component.AlbumCover
import com.storybox.ui.theme.PauseIcon
import com.storybox.ui.theme.SkipNextIcon
import com.storybox.ui.theme.SkipPreviousIcon
import com.storybox.ui.util.TimeFormat
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerScreenState,
    onEvent: (PlayerEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val timerFinishedText = stringResource(R.string.player_timer_finished)
    LaunchedEffect(state.timerFinished) {
        if (state.timerFinished) {
            snackbarHostState.showSnackbar(timerFinishedText)
            onEvent(PlayerEvent.TimerMessageShown)
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.player_title)) },
                navigationIcon = {
                    IconButton(onClick = { onEvent(PlayerEvent.Back) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        val playback = state.playback
        if (playback.trackId == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Text(
                    text = stringResource(R.string.player_no_track),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    textAlign = TextAlign.Center
                )
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            AlbumCover(
                coverUri = playback.coverUri,
                contentDescription = stringResource(
                    R.string.cd_album_cover,
                    playback.albumTitle ?: stringResource(R.string.player_album_unnamed)
                ),
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .sizeIn(maxWidth = 300.dp, maxHeight = 300.dp)
                    .aspectRatio(1f)
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = playback.trackTitle.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            val albumTitle = playback.albumTitle ?: stringResource(R.string.player_album_unnamed)
            val albumId = playback.albumId
            Text(
                text = albumTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = albumId != null) {
                    if (albumId != null) onEvent(PlayerEvent.OpenAlbum)
                }
            )
            Spacer(modifier = Modifier.height(12.dp))

            playback.error?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = error.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onEvent(PlayerEvent.SkipError) }) {
                            Text(stringResource(R.string.action_skip_track))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            var dragFraction by remember { mutableStateOf<Float?>(null) }
            val hasDuration = playback.durationMs > 0L
            val shownFraction = dragFraction ?: playback.progress
            val displayedPosition = if (dragFraction != null && hasDuration) {
                (playback.durationMs * dragFraction!!).toLong()
            } else {
                playback.positionMs
            }
            Slider(
                value = shownFraction.coerceIn(0f, 1f),
                onValueChange = { dragFraction = it },
                onValueChangeFinished = {
                    val fraction = dragFraction
                    dragFraction = null
                    if (fraction != null) onEvent(PlayerEvent.SeekToFraction(fraction))
                },
                enabled = hasDuration,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (hasDuration) {
                    Text(
                        text = TimeFormat.duration(displayedPosition),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.player_remaining,
                            TimeFormat.duration((playback.durationMs - displayedPosition).coerceAtLeast(0L))
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = stringResource(R.string.player_unknown_duration),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                IconButton(
                    onClick = { onEvent(PlayerEvent.Previous) },
                    enabled = playback.hasPrevious,
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(
                        imageVector = SkipPreviousIcon,
                        contentDescription = stringResource(R.string.action_previous),
                        modifier = Modifier.size(36.dp)
                    )
                }
                FilledIconButton(
                    onClick = { onEvent(PlayerEvent.TogglePlayPause) },
                    modifier = Modifier.size(72.dp)
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) PauseIcon else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (playback.isPlaying) R.string.action_pause else R.string.action_play
                        ),
                        modifier = Modifier.size(40.dp)
                    )
                }
                IconButton(
                    onClick = { onEvent(PlayerEvent.Next) },
                    enabled = playback.hasNext,
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(
                        imageVector = SkipNextIcon,
                        contentDescription = stringResource(R.string.action_next),
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = { onEvent(PlayerEvent.ShowSpeedDialog) }) {
                    Text(
                        text = stringResource(
                            R.string.player_speed,
                            TimeFormat.speed(playback.speed)
                        ),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                TextButton(onClick = { onEvent(PlayerEvent.ShowTimerDialog) }) {
                    Text(
                        text = timerButtonLabel(playback.sleepTimer),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (state.showSpeedDialog) {
        SpeedDialog(
            currentSpeed = state.playback.speed,
            onEvent = onEvent
        )
    }
    if (state.showTimerDialog) {
        TimerDialog(
            currentTimer = state.playback.sleepTimer,
            onEvent = onEvent
        )
    }
}

@Composable
private fun timerButtonLabel(timer: SleepTimerState): String {
    return when (timer) {
        SleepTimerState.Off -> stringResource(R.string.player_timer_off)
        is SleepTimerState.Countdown -> stringResource(
            R.string.player_timer_remaining,
            TimeFormat.duration(timer.remainMs)
        )
        is SleepTimerState.TrackEnd -> stringResource(R.string.player_timer_track_end)
    }
}

@Composable
private fun SpeedDialog(
    currentSpeed: Float,
    onEvent: (PlayerEvent) -> Unit
) {
    val options = listOf(
        0.75f to R.string.settings_speed_075,
        1.0f to R.string.settings_speed_100,
        1.25f to R.string.settings_speed_125,
        1.5f to R.string.settings_speed_150,
        2.0f to R.string.settings_speed_200
    )
    AlertDialog(
        onDismissRequest = { onEvent(PlayerEvent.DismissSpeedDialog) },
        title = { Text(stringResource(R.string.player_speed_dialog_title)) },
        text = {
            Column {
                options.forEach { (speed, labelRes) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEvent(PlayerEvent.SelectSpeed(speed)) }
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(
                            selected = abs(currentSpeed - speed) < 0.01f,
                            onClick = { onEvent(PlayerEvent.SelectSpeed(speed)) }
                        )
                        Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onEvent(PlayerEvent.DismissSpeedDialog) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun TimerDialog(
    currentTimer: SleepTimerState,
    onEvent: (PlayerEvent) -> Unit
) {
    val options = listOf(
        SleepTimerOption.OFF to R.string.player_timer_option_off,
        SleepTimerOption.MIN15 to R.string.player_timer_option_15,
        SleepTimerOption.MIN30 to R.string.player_timer_option_30,
        SleepTimerOption.MIN45 to R.string.player_timer_option_45,
        SleepTimerOption.MIN60 to R.string.player_timer_option_60,
        SleepTimerOption.TRACK_END to R.string.player_timer_option_track_end
    )
    val selectedOption = when (currentTimer) {
        SleepTimerState.Off -> SleepTimerOption.OFF
        is SleepTimerState.Countdown -> currentTimer.option
        is SleepTimerState.TrackEnd -> SleepTimerOption.TRACK_END
    }
    AlertDialog(
        onDismissRequest = { onEvent(PlayerEvent.DismissTimerDialog) },
        title = { Text(stringResource(R.string.player_timer_dialog_title)) },
        text = {
            Column {
                options.forEach { (option, labelRes) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEvent(PlayerEvent.SelectTimer(option)) }
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(
                            selected = selectedOption == option,
                            onClick = { onEvent(PlayerEvent.SelectTimer(option)) }
                        )
                        Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onEvent(PlayerEvent.DismissTimerDialog) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
