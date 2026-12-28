package com.storybox.ui.album

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.storybox.R
import com.storybox.domain.model.Track
import com.storybox.ui.component.AlbumCover
import com.storybox.ui.util.TimeFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumEditScreen(
    state: AlbumEditUiState,
    onEvent: (AlbumEditEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val pickCover = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            onEvent(AlbumEditEvent.CoverPicked(uri.toString()))
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.isNew) R.string.album_edit_title_new else R.string.album_edit_title_edit
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onEvent(AlbumEditEvent.Back) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (!state.loading && !state.missing) {
                        TextButton(
                            onClick = { onEvent(AlbumEditEvent.Save) },
                            enabled = !state.saving && state.name.isNotBlank()
                        ) {
                            Text(stringResource(R.string.action_save))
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
                state.loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                state.missing -> {
                    Text(
                        text = stringResource(R.string.album_detail_not_found),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp)
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "cover") {
                            CoverSection(
                                state = state,
                                onPickCover = { pickCover.launch("image/*") },
                                onEvent = onEvent
                            )
                        }
                        item(key = "name") {
                            OutlinedTextField(
                                value = state.name,
                                onValueChange = { onEvent(AlbumEditEvent.NameChange(it)) },
                                label = { Text(stringResource(R.string.album_edit_name_label)) },
                                isError = state.nameError,
                                supportingText = if (state.nameError) {
                                    { Text(stringResource(R.string.album_edit_name_error)) }
                                } else {
                                    null
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item(key = "description") {
                            OutlinedTextField(
                                value = state.description,
                                onValueChange = { onEvent(AlbumEditEvent.DescriptionChange(it)) },
                                label = { Text(stringResource(R.string.album_edit_description_label)) },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item(key = "age") {
                            OutlinedTextField(
                                value = state.ageRange,
                                onValueChange = { onEvent(AlbumEditEvent.AgeRangeChange(it)) },
                                label = { Text(stringResource(R.string.album_edit_age_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item(key = "tags") {
                            OutlinedTextField(
                                value = state.tagsText,
                                onValueChange = { onEvent(AlbumEditEvent.TagsChange(it)) },
                                label = { Text(stringResource(R.string.album_edit_tags_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (state.saveError || state.coverError || state.deleteError) {
                            item(key = "errors") {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (state.saveError) {
                                        Text(
                                            text = stringResource(R.string.album_edit_error),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    if (state.coverError) {
                                        Text(
                                            text = stringResource(R.string.album_edit_cover_error),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    if (state.deleteError) {
                                        Text(
                                            text = stringResource(R.string.album_delete_error),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                        item(key = "save_button") {
                            Button(
                                onClick = { onEvent(AlbumEditEvent.Save) },
                                enabled = !state.saving && state.name.isNotBlank(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                        if (!state.isNew && state.albumId != null) {
                            item(key = "album_tracks_title") {
                                SectionTitle(stringResource(R.string.album_edit_album_tracks_title))
                            }
                            if (state.albumTracks.isEmpty()) {
                                item(key = "album_tracks_empty") {
                                    HintText(stringResource(R.string.album_edit_album_tracks_empty))
                                }
                            } else {
                                items(state.albumTracks, key = { "album_track_${it.id}" }) { track ->
                                    EditTrackRow(
                                        track = track,
                                        actionLabel = stringResource(R.string.album_edit_remove_track),
                                        onAction = { onEvent(AlbumEditEvent.RemoveFromAlbum(track.id)) }
                                    )
                                }
                            }
                            item(key = "unassigned_title") {
                                SectionTitle(stringResource(R.string.album_edit_unassigned_title))
                            }
                            if (state.unassignedTracks.isEmpty()) {
                                item(key = "unassigned_empty") {
                                    HintText(stringResource(R.string.album_edit_unassigned_empty))
                                }
                            } else {
                                items(state.unassignedTracks, key = { "unassigned_${it.id}" }) { track ->
                                    EditTrackRow(
                                        track = track,
                                        actionLabel = stringResource(R.string.album_edit_add_track),
                                        onAction = { onEvent(AlbumEditEvent.AddUnassigned(track.id)) }
                                    )
                                }
                            }
                        } else {
                            item(key = "unassigned_hint_new") {
                                HintText(stringResource(R.string.album_edit_unassigned_hint_new))
                            }
                        }
                        if (!state.isNew) {
                            item(key = "delete_album") {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { onEvent(AlbumEditEvent.OpenDeleteAlbum) },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.album_edit_delete_album))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val sourceCount = state.sourceConfirmCount
    val dialog = state.deleteDialog
    if (sourceCount != null) {
        AlertDialog(
            onDismissRequest = { onEvent(AlbumEditEvent.DismissSourceConfirm) },
            title = { Text(stringResource(R.string.album_delete_source_confirm_title)) },
            text = { Text(stringResource(R.string.album_delete_source_confirm_message, sourceCount)) },
            confirmButton = {
                Button(
                    onClick = { onEvent(AlbumEditEvent.ConfirmSourceDelete) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete_source_confirm_positive))
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(AlbumEditEvent.DismissSourceConfirm) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    } else if (dialog != null) {
        AlertDialog(
            onDismissRequest = { onEvent(AlbumEditEvent.DismissDeleteAlbum) },
            title = { Text(stringResource(R.string.album_delete_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.album_delete_dialog_message, state.name))
                    CheckboxRow(
                        checked = dialog.deleteTracks,
                        label = stringResource(R.string.album_delete_checkbox_tracks),
                        onCheckedChange = { onEvent(AlbumEditEvent.ToggleDeleteTracks(it)) }
                    )
                    CheckboxRow(
                        checked = dialog.deleteSource,
                        enabled = dialog.deleteTracks,
                        label = stringResource(R.string.album_delete_checkbox_source),
                        onCheckedChange = { onEvent(AlbumEditEvent.ToggleDeleteSource(it)) }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onEvent(AlbumEditEvent.ConfirmDeleteAlbum) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(AlbumEditEvent.DismissDeleteAlbum) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun CoverSection(
    state: AlbumEditUiState,
    onPickCover: () -> Unit,
    onEvent: (AlbumEditEvent) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.album_edit_cover_section))
        Row(verticalAlignment = Alignment.CenterVertically) {
            AlbumCover(
                coverUri = state.coverUri,
                contentDescription = stringResource(
                    R.string.cd_album_cover,
                    state.name.ifBlank { stringResource(R.string.album_edit_cover_section) }
                ),
                modifier = Modifier.size(96.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = onPickCover) {
                    Text(stringResource(R.string.album_edit_pick_cover))
                }
                if (state.coverUri != null) {
                    TextButton(onClick = { onEvent(AlbumEditEvent.ClearCover) }) {
                        Text(stringResource(R.string.album_edit_clear_cover))
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.album_edit_cover_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.coverError) {
            Text(
                text = stringResource(R.string.album_edit_cover_error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun EditTrackRow(
    track: Track,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.durationMs?.let { TimeFormat.duration(it) }
                        ?: stringResource(R.string.album_detail_unknown_duration),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun CheckboxRow(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
        Text(
            text = label,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    }
}
