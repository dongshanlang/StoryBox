package com.storybox.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.storybox.R
import com.storybox.playback.SleepTimerOption
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = { onEvent(SettingsEvent.Back) }) {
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
        if (state.loading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "speed") {
                SettingsCard {
                    SettingsTitle(stringResource(R.string.settings_speed_title))
                    SettingsDesc(stringResource(R.string.settings_speed_desc))
                    val speeds = listOf(
                        0.75f to R.string.settings_speed_075,
                        1.0f to R.string.settings_speed_100,
                        1.25f to R.string.settings_speed_125,
                        1.5f to R.string.settings_speed_150,
                        2.0f to R.string.settings_speed_200
                    )
                    speeds.forEach { (speed, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEvent(SettingsEvent.SelectSpeed(speed)) }
                                .padding(vertical = 2.dp)
                        ) {
                            RadioButton(
                                selected = abs(state.speed - speed) < 0.01f,
                                onClick = { onEvent(SettingsEvent.SelectSpeed(speed)) }
                            )
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            item(key = "timer") {
                SettingsCard {
                    SettingsTitle(stringResource(R.string.settings_timer_title))
                    SettingsDesc(stringResource(R.string.settings_timer_desc))
                    val options = listOf(
                        SleepTimerOption.OFF to R.string.player_timer_option_off,
                        SleepTimerOption.MIN15 to R.string.player_timer_option_15,
                        SleepTimerOption.MIN30 to R.string.player_timer_option_30,
                        SleepTimerOption.MIN45 to R.string.player_timer_option_45,
                        SleepTimerOption.MIN60 to R.string.player_timer_option_60,
                        SleepTimerOption.TRACK_END to R.string.player_timer_option_track_end
                    )
                    options.forEach { (option, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEvent(SettingsEvent.SelectDefaultTimer(option)) }
                                .padding(vertical = 2.dp)
                        ) {
                            RadioButton(
                                selected = state.defaultSleepTimer == option,
                                onClick = { onEvent(SettingsEvent.SelectDefaultTimer(option)) }
                            )
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            item(key = "parent_lock") {
                SettingsCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            SettingsTitle(stringResource(R.string.settings_parent_lock_title))
                            SettingsDesc(stringResource(R.string.settings_parent_lock_desc))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        val lockLabel = stringResource(R.string.settings_parent_lock_title)
                        Switch(
                            checked = state.parentLockEnabled,
                            onCheckedChange = { onEvent(SettingsEvent.SetParentLock(it)) },
                            modifier = Modifier.semantics { contentDescription = lockLabel }
                        )
                    }
                }
            }
            item(key = "notification") {
                SettingsCard {
                    SettingsTitle(stringResource(R.string.settings_notification_title))
                    SettingsDesc(
                        stringResource(
                            if (state.notificationGranted) {
                                R.string.settings_notification_granted
                            } else {
                                R.string.settings_notification_denied
                            }
                        )
                    )
                    if (!state.notificationGranted) {
                        Button(onClick = { onEvent(SettingsEvent.OpenNotificationSettings) }) {
                            Text(stringResource(R.string.settings_notification_open))
                        }
                    }
                }
            }
            item(key = "background_help") {
                SettingsCard {
                    SettingsTitle(stringResource(R.string.settings_background_help_title))
                    SettingsDesc(stringResource(R.string.settings_background_help_body))
                }
            }
            item(key = "about") {
                SettingsCard {
                    SettingsTitle(stringResource(R.string.settings_about_title))
                    SettingsDesc(stringResource(R.string.settings_version, state.versionName))
                    SettingsDesc(stringResource(R.string.settings_offline))
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun SettingsDesc(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
