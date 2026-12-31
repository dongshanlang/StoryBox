package com.storybox.ui.importflow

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.storybox.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    state: ImportUiState,
    onEvent: (ImportEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onEvent(ImportEvent.FolderPicked(uri.toString()))
        }
    }
    val folderPickerForDirs = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onEvent(ImportEvent.FolderPickedForDirs(uri.toString()))
        }
    }
    val dispatch: (ImportEvent) -> Unit = { event ->
        when (event) {
            ImportEvent.PickFolder -> folderPicker.launch(null)
            ImportEvent.PickFolderForDirs -> folderPickerForDirs.launch(null)
            else -> onEvent(event)
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.import_title)) },
                navigationIcon = {
                    IconButton(onClick = { onEvent(ImportEvent.Back) }) {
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (state.step) {
                ImportStep.IDLE -> IdleContent(
                    onPickFolder = { dispatch(ImportEvent.PickFolder) },
                    onPickFolderByDir = { dispatch(ImportEvent.PickFolderForDirs) },
                    modifier = Modifier.align(Alignment.Center)
                )
                ImportStep.SCANNING -> ScanningContent(modifier = Modifier.align(Alignment.Center))
                ImportStep.EMPTY -> EmptyContent(
                    onPickFolder = { dispatch(ImportEvent.PickFolder) },
                    modifier = Modifier.align(Alignment.Center)
                )
                ImportStep.CHOOSE -> ChooseAlbumContent(state = state, onEvent = dispatch)
                ImportStep.CHOOSE_DIR -> ChooseDirectoryContent(state = state, onEvent = dispatch)
                ImportStep.IMPORTING -> ImportingContent(
                    state = state,
                    onEvent = dispatch,
                    modifier = Modifier.align(Alignment.Center)
                )
                ImportStep.IMPORTING_DIR -> ImportingDirContent(
                    state = state,
                    onEvent = dispatch,
                    modifier = Modifier.align(Alignment.Center)
                )
                ImportStep.FINISHED -> FinishedContent(
                    state = state,
                    onEvent = dispatch
                )
            }
        }
    }

    state.error?.let { error ->
        val message = importErrorText(error)
        AlertDialog(
            onDismissRequest = { onEvent(ImportEvent.DismissError) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { onEvent(ImportEvent.DismissError) }) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        )
    }
}

@Composable
private fun importErrorText(error: ImportError): String {
    return when (error) {
        ImportError.SCAN -> stringResource(R.string.import_error_scan)
        ImportError.PERMISSION -> stringResource(R.string.import_error_permission)
        ImportError.NO_ALBUM -> stringResource(R.string.import_error_no_album)
        ImportError.NAME_REQUIRED -> stringResource(R.string.import_error_name_required)
        ImportError.IMPORT -> stringResource(R.string.import_error_import)
    }
}

@Composable
private fun IdleContent(
    onPickFolder: () -> Unit,
    onPickFolderByDir: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp)
        )
        Text(
            text = stringResource(R.string.import_pick_folder_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(
            onClick = onPickFolder,
            modifier = Modifier.height(52.dp)
        ) {
            Text(stringResource(R.string.import_pick_folder), style = MaterialTheme.typography.titleMedium)
        }
        Text(
            text = stringResource(R.string.import_pick_folder_by_dir_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        OutlinedButton(
            onClick = onPickFolderByDir,
            modifier = Modifier.height(52.dp)
        ) {
            Text(stringResource(R.string.import_pick_folder_by_dir), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ScanningContent(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.import_scanning),
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@Composable
private fun EmptyContent(
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.import_empty),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        OutlinedButton(
            onClick = onPickFolder,
            modifier = Modifier.height(52.dp)
        ) {
            Text(stringResource(R.string.import_pick_folder), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ChooseAlbumContent(
    state: ImportUiState,
    onEvent: (ImportEvent) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "title") {
            Text(
                text = stringResource(R.string.import_choose_album, state.scannedCount),
                style = MaterialTheme.typography.titleMedium
            )
        }
        if (state.albums.isNotEmpty()) {
            item(key = "existing_title") {
                Text(
                    text = stringResource(R.string.import_choose_existing),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(items = state.albums, key = { it.id }) { album ->
                SelectRow(
                    selected = !state.useNewAlbum && state.selectedAlbumId == album.id,
                    title = album.name,
                    subtitle = stringResource(R.string.home_album_tracks_count, album.trackCount),
                    onClick = { onEvent(ImportEvent.SelectAlbum(album.id)) }
                )
            }
        }
        item(key = "new_album") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectRow(
                    selected = state.useNewAlbum,
                    title = stringResource(R.string.import_new_album),
                    subtitle = null,
                    onClick = { onEvent(ImportEvent.SelectNewAlbum) }
                )
                if (state.useNewAlbum) {
                    OutlinedTextField(
                        value = state.newAlbumName,
                        onValueChange = { onEvent(ImportEvent.NewAlbumNameChange(it)) },
                        label = { Text(stringResource(R.string.import_new_album_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        item(key = "start") {
            val canStart = if (state.useNewAlbum) {
                state.newAlbumName.isNotBlank()
            } else {
                state.selectedAlbumId != null
            }
            Button(
                onClick = { onEvent(ImportEvent.StartImport) },
                enabled = canStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(R.string.import_start), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun SelectRow(
    selected: Boolean,
    title: String,
    subtitle: String?,
    onClick: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportingContent(
    state: ImportUiState,
    onEvent: (ImportEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = state.progress
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.import_importing, progress.processed, progress.total),
            style = MaterialTheme.typography.titleMedium
        )
        LinearProgressIndicator(
            progress = {
                if (progress.total > 0) progress.processed.toFloat() / progress.total else 0f
            },
            modifier = Modifier.fillMaxWidth()
        )
        progress.currentFileName?.let { fileName ->
            Text(
                text = stringResource(R.string.import_current_file, fileName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedButton(
            onClick = { onEvent(ImportEvent.CancelImport) },
            modifier = Modifier.height(48.dp)
        ) {
            Text(stringResource(R.string.import_cancel))
        }
    }
}

@Composable
private fun ChooseDirectoryContent(
    state: ImportUiState,
    onEvent: (ImportEvent) -> Unit
) {
    val totalFiles = state.directoryGroups.sumOf { it.files.size }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "summary") {
            Text(
                text = stringResource(R.string.import_choose_dir_summary, state.directoryGroups.size, totalFiles),
                style = MaterialTheme.typography.titleMedium
            )
        }
        items(items = state.directoryGroups, key = { it.albumName }) { group ->
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = group.albumName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.import_dir_group_item, group.albumName, group.files.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item(key = "start") {
            Button(
                onClick = { onEvent(ImportEvent.StartDirectoryImport) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(stringResource(R.string.import_start), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun ImportingDirContent(
    state: ImportUiState,
    onEvent: (ImportEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = state.dirProgress
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(R.string.import_dir_importing, progress.processed, progress.total),
            style = MaterialTheme.typography.titleMedium
        )
        LinearProgressIndicator(
            progress = {
                if (progress.total > 0) progress.processed.toFloat() / progress.total else 0f
            },
            modifier = Modifier.fillMaxWidth()
        )
        progress.currentAlbumName?.let { name ->
            Text(
                text = stringResource(R.string.import_dir_current_album, name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedButton(
            onClick = { onEvent(ImportEvent.CancelImport) },
            modifier = Modifier.height(48.dp)
        ) {
            Text(stringResource(R.string.import_cancel))
        }
    }
}

@Composable
private fun FinishedContent(
    state: ImportUiState,
    onEvent: (ImportEvent) -> Unit
) {
    val summary = state.summary
    val dirSummary = state.dirSummary
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(
                if (state.cancelled) R.string.import_cancelled_title else R.string.import_finished_title
            ),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        if (dirSummary != null) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.import_result_imported, dirSummary.imported),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.import_dir_result_created, dirSummary.albumsCreated),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (dirSummary.albumsMerged > 0) {
                        Text(
                            text = stringResource(R.string.import_dir_result_merged, dirSummary.albumsMerged),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    if (dirSummary.failed > 0) {
                        Text(
                            text = stringResource(R.string.import_result_failed_unknown, dirSummary.failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (dirSummary.albumsDropped > 0) {
                        Text(
                            text = stringResource(R.string.import_dir_result_dropped, dirSummary.albumsDropped),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (summary != null) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.import_result_imported, summary.imported),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    if (summary.skipped > 0) {
                        Text(
                            text = stringResource(R.string.import_result_skipped, summary.skipped),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    if (summary.failed > 0) {
                        Text(
                            text = stringResource(R.string.import_result_failed_unknown, summary.failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.cancelled) {
                        Text(
                            text = stringResource(R.string.import_result_cancelled_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (summary.skippedDuplicates.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.import_duplicates_hint,
                                summary.skippedDuplicates.size
                            ),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Button(onClick = { onEvent(ImportEvent.ImportDuplicatesAnyway) }) {
                            Text(stringResource(R.string.import_import_duplicates))
                        }
                    }
                }
            }
        }
        Button(
            onClick = { onEvent(ImportEvent.BackHome) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(stringResource(R.string.import_back_home), style = MaterialTheme.typography.titleMedium)
        }
    }
}
