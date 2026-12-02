package io.github.aedev.flow.ui.screens.settings.forkupdate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.update.fork.ForkUpdateAuth
import io.github.aedev.flow.data.update.fork.ForkUpdates
import io.github.aedev.flow.ui.components.settings.SettingsGroupScope
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Fork: the row under Check for updates that holds an optional GitHub token, needed only if the fork goes private. */
internal fun SettingsGroupScope.forkUpdateTokenRow() {
    row("home.fork_update_token") { shape -> ForkUpdateTokenRow(shape) }
}

@HiltViewModel
class ForkUpdateTokenViewModel
    @Inject
    constructor(
        private val auth: ForkUpdateAuth,
    ) : ViewModel() {
        val hasToken: StateFlow<Boolean> = auth.hasToken

        fun save(token: String?) {
            viewModelScope.launch { auth.setToken(token) }
        }
    }

@Composable
private fun ForkUpdateTokenRow(
    shape: Shape,
    viewModel: ForkUpdateTokenViewModel = hiltViewModel(),
) {
    val hasToken by viewModel.hasToken.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    FlowNavRow(
        title = stringResource(R.string.fork_update_token),
        supportingText = stringResource(if (hasToken) R.string.fork_update_token_set else R.string.fork_update_token_missing),
        leadingIcon = Icons.Outlined.Key,
        showChevron = false,
        shape = shape,
        onClick = { editing = true },
    )
    if (editing) {
        ForkUpdateTokenDialog(hasToken = hasToken, onSave = viewModel::save, onDismiss = { editing = false })
    }
}

/** The token is never shown again once saved: the field starts empty, and Save replaces it. */
@Composable
private fun ForkUpdateTokenDialog(
    hasToken: Boolean,
    onSave: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var token by rememberSaveable { mutableStateOf("") }
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fork_update_token)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.fork_update_token_note, ForkUpdates.REPO),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.fork_update_token_field)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(token)
                    onDismiss()
                },
                enabled = token.isNotBlank(),
            ) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = {
            Row {
                if (hasToken) {
                    TextButton(onClick = {
                        onSave(null)
                        onDismiss()
                    }) { Text(stringResource(R.string.delete)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
            }
        },
    )
}
