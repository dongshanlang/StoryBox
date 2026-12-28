package com.storybox.ui.parentlock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.storybox.R
import kotlin.math.ceil

@Composable
fun ParentLockDialog(
    state: ParentLockUiState,
    onEvent: (ParentLockDialogEvent) -> Unit
) {
    if (!state.visible) return
    val inCooldown = state.error is ParentLockError.Cooldown
    Dialog(
        onDismissRequest = { onEvent(ParentLockDialogEvent.Dismiss) },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.parent_lock_title),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = stringResource(R.string.parent_lock_message, state.a, state.b),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = state.input,
                    onValueChange = { onEvent(ParentLockDialogEvent.InputChange(it)) },
                    enabled = !inCooldown,
                    singleLine = true,
                    label = { Text(stringResource(R.string.parent_lock_input_hint)) },
                    isError = state.error != ParentLockError.None,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                val errorText = when (val error = state.error) {
                    ParentLockError.None -> null
                    ParentLockError.Empty -> stringResource(R.string.parent_lock_error_empty)
                    is ParentLockError.Wrong -> stringResource(
                        R.string.parent_lock_error_wrong,
                        error.remainingAttempts
                    )
                    is ParentLockError.Cooldown -> stringResource(
                        R.string.parent_lock_error_cooldown,
                        ceil(error.remainMs / 1000.0).toInt().coerceAtLeast(1)
                    )
                }
                if (errorText != null) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { onEvent(ParentLockDialogEvent.Dismiss) }) {
                        Text(stringResource(R.string.parent_lock_cancel))
                    }
                    Button(
                        onClick = { onEvent(ParentLockDialogEvent.Submit) },
                        enabled = !inCooldown
                    ) {
                        Text(stringResource(R.string.parent_lock_confirm))
                    }
                }
            }
        }
    }
}
