package com.storybox.ui.album

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.storybox.R
import com.storybox.domain.model.ContinueKind
import com.storybox.ui.component.AlbumCover
import com.storybox.ui.component.TrackRow
import com.storybox.ui.util.TimeFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    state: AlbumDetailUiState,
    onEvent: (AlbumDetailEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val messageText = state.message?.let { albumDetailMessageText(it) }
    LaunchedEffect(messageText) {
        if (messageText != null) {
            snackbarHostState.showSnackbar(messageText)
            onEvent(AlbumDetailEvent.MessageShown)
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.name.ifBlank { stringResource(R.string.album_detail_title) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onEvent(AlbumDetailEvent.Back) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (!state.loading && !state.missing) {
                        IconButton(onClick = { onEvent(AlbumDetailEvent.EditAlbum) }) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = stringResource(R.string.cd_edit_album)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                state.loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                state.missing -> {
                    Text(
                        text = stringResource(R.string.album_detail_not_found),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        textAlign = TextAlign.Center
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "header") {
                            AlbumHeader(
                                state = state,
                                onPlayAllOrContinue = { onEvent(AlbumDetailEvent.PlayAllOrContinue) }
                            )
                        }
                        if (state.tracks.isEmpty()) {
                            item(key = "empty_tracks") {
                                Text(
                                    text = stringResource(R.string.album_detail_empty_tracks),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            items(items = state.tracks, key = { it.trackId }) { row ->
                                TrackRow(
                                    state = row,
                                    onClick = { onEvent(AlbumDetailEvent.PlayTrack(row.trackId)) },
                                    onLongClick = { onEvent(AlbumDetailEvent.TrackLongPress(row.trackId)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    state.actionMenu?.let { menu ->
        TrackActionMenuDialog(
            menu = menu,
            onEvent = onEvent
        )
    }
    state.renameDialog?.let { dialog ->
        RenameTrackDialog(dialog = dialog, onEvent = onEvent)
    }
    state.sourceConfirm?.let { confirm ->
        SourceConfirmDialogForTrack(confirm = confirm, onEvent = onEvent)
    } ?: state.deleteDialog?.let { dialog ->
        DeleteTrackDialog(dialog = dialog, onEvent = onEvent)
    }
}

@Composable
private fun albumDetailMessageText(message: AlbumDetailMessage): String {
    return when (message) {
        AlbumDetailMessage.TrackRemoved -> stringResource(R.string.delete_track_done)
        AlbumDetailMessage.TrackRemovedSourceOk -> stringResource(R.string.delete_track_source_ok)
        is AlbumDetailMessage.TrackRemovedSourceFailed ->
            stringResource(R.string.delete_track_source_failed, message.count)
        AlbumDetailMessage.TrackUnavailable -> stringResource(R.string.album_detail_track_unavailable)
    }
}

@Composable
private fun AlbumHeader(
    state: AlbumDetailUiState,
    onPlayAllOrContinue: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AlbumCover(
                coverUri = state.coverUri,
                contentDescription = stringResource(R.string.cd_album_cover, state.name),
                modifier = Modifier.size(96.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (state.ageRange.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.album_detail_age_range, state.ageRange),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                state.totalDurationMs?.let { total ->
                    Text(
                        text = stringResource(
                            R.string.album_detail_total_duration,
                            TimeFormat.duration(total)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.description.isNotBlank()) {
                    Text(
                        text = state.description,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.tags.isNotEmpty()) {
                    Text(
                        text = state.tags.joinToString(" · ") { "#$it" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { state.percent / 100f },
                modifier = Modifier
                    .weight(1f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.album_detail_progress_percent, state.percent),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
        }
        Button(
            onClick = onPlayAllOrContinue,
            enabled = state.tracks.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            val label = when (state.continueLabel.kind) {
                ContinueKind.CONTINUE -> stringResource(
                    R.string.album_detail_continue,
                    state.continueLabel.trackIndex ?: 1
                )
                ContinueKind.FINISHED -> stringResource(R.string.album_detail_replay)
                ContinueKind.NONE -> stringResource(R.string.album_detail_play_all)
            }
            Text(text = label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun TrackActionMenuDialog(
    menu: ActionMenuUi,
    onEvent: (AlbumDetailEvent) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onEvent(AlbumDetailEvent.ActionDismiss) },
        title = { Text(stringResource(R.string.album_detail_actions_title, menu.title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TrackActionItem(
                    label = stringResource(R.string.album_detail_action_rename),
                    enabled = true,
                    onClick = { onEvent(AlbumDetailEvent.ActionRename(menu.trackId)) }
                )
                TrackActionItem(
                    label = stringResource(R.string.album_detail_action_move_up),
                    enabled = menu.canMoveUp,
                    onClick = { onEvent(AlbumDetailEvent.ActionMoveUp(menu.trackId)) }
                )
                TrackActionItem(
                    label = stringResource(R.string.album_detail_action_move_down),
                    enabled = menu.canMoveDown,
                    onClick = { onEvent(AlbumDetailEvent.ActionMoveDown(menu.trackId)) }
                )
                TrackActionItem(
                    label = stringResource(R.string.album_detail_action_remove),
                    enabled = true,
                    onClick = { onEvent(AlbumDetailEvent.ActionRemoveFromAlbum(menu.trackId)) }
                )
                TrackActionItem(
                    label = stringResource(R.string.album_detail_action_delete),
                    enabled = true,
                    isDestructive = true,
                    onClick = { onEvent(AlbumDetailEvent.ActionDelete(menu.trackId)) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onEvent(AlbumDetailEvent.ActionDismiss) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun TrackActionItem(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    isDestructive: Boolean = false
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Text(
            text = label,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Start,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                isDestructive -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
        )
    }
}

@Composable
private fun RenameTrackDialog(
    dialog: RenameDialogUi,
    onEvent: (AlbumDetailEvent) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onEvent(AlbumDetailEvent.RenameDismiss) },
        title = { Text(stringResource(R.string.rename_dialog_title)) },
        text = {
            OutlinedTextField(
                value = dialog.value,
                onValueChange = { onEvent(AlbumDetailEvent.RenameInputChange(it)) },
                label = { Text(stringResource(R.string.rename_dialog_label)) },
                isError = dialog.error,
                supportingText = if (dialog.error) {
                    { Text(stringResource(R.string.rename_dialog_error)) }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onEvent(AlbumDetailEvent.RenameConfirm) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = { onEvent(AlbumDetailEvent.RenameDismiss) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun DeleteTrackDialog(
    dialog: DeleteTrackDialogUi,
    onEvent: (AlbumDetailEvent) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onEvent(AlbumDetailEvent.DeleteDismiss) },
        title = { Text(stringResource(R.string.delete_track_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.delete_track_dialog_message, dialog.title))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onEvent(AlbumDetailEvent.DeleteToggleSource(!dialog.deleteSource))
                        }
                ) {
                    Checkbox(
                        checked = dialog.deleteSource,
                        onCheckedChange = { onEvent(AlbumDetailEvent.DeleteToggleSource(it)) }
                    )
                    Text(stringResource(R.string.delete_track_checkbox_source))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onEvent(AlbumDetailEvent.DeleteConfirm) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = { onEvent(AlbumDetailEvent.DeleteDismiss) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun SourceConfirmDialogForTrack(
    confirm: SourceConfirmUi,
    onEvent: (AlbumDetailEvent) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onEvent(AlbumDetailEvent.SourceConfirmDismiss) },
        title = { Text(stringResource(R.string.delete_source_confirm_title)) },
        text = { Text(stringResource(R.string.delete_source_confirm_message)) },
        confirmButton = {
            Button(
                onClick = { onEvent(AlbumDetailEvent.SourceConfirmConfirm) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.delete_source_confirm_positive))
            }
        },
        dismissButton = {
            TextButton(onClick = { onEvent(AlbumDetailEvent.SourceConfirmDismiss) }) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
