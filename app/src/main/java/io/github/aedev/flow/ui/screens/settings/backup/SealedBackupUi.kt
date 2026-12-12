package io.github.aedev.flow.ui.screens.settings.backup

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.backup.BackupCoordinator
import io.github.aedev.flow.data.backup.BackupOperation
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** Shorter than this, a passphrase is too easy to guess for a file that may leave the phone. */
internal const val MIN_PASSPHRASE_LENGTH = 8

private const val SEALED_MIME = "application/octet-stream"
private val FieldSpacing = 12.dp

private fun sealedFileName(now: Instant = Instant.now()) = "flow_encrypted_backup_${now.toEpochMilli()}.flowenc"

/** Where a sealed full backup's export stands: asking for the passphrase, or holding it while the save dialog is open. */
@Stable
internal class SealedExportState {
    var asking by mutableStateOf(false)
        private set
    internal var held: CharArray? = null

    fun start() {
        asking = true
    }

    internal fun stopAsking() {
        asking = false
    }
}

@Composable
internal fun rememberSealedExportState() = remember { SealedExportState() }

/** The passphrase dialog and the save dialog of a sealed full backup; [start] reports whether the export began. */
@Composable
internal fun SealedExportHost(
    state: SealedExportState,
    coordinator: BackupCoordinator,
    start: (Boolean) -> Unit,
) {
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SEALED_MIME)) { uri: Uri? ->
            val passphrase = state.held ?: return@rememberLauncherForActivityResult
            state.held = null
            if (uri == null) passphrase.fill(Char.MIN_VALUE) else start(coordinator.exportSealed(uri, passphrase))
        }
    if (state.asking) {
        SealPassphraseDialog(
            onSeal = { passphrase ->
                state.held?.fill(Char.MIN_VALUE)
                state.held = passphrase
                state.stopAsking()
                picker.launch(sealedFileName())
            },
            onDismiss = state::stopAsking,
        )
    }
}

/** The passphrase dialog that turns Encrypt backups on, while [asking]; [onSet] takes the passphrase and wipes it. */
@Composable
internal fun EncryptBackupsHost(
    asking: StateFlow<Boolean>,
    onSet: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    val open by asking.collectAsStateWithLifecycle()
    if (open) SealPassphraseDialog(onSeal = onSet, onDismiss = onDismiss, message = R.string.encrypt_backups_set_text)
}

/** The passphrase prompt for a sealed full backup picked to restore, on any screen that restores one. */
@Composable
internal fun SealedRestorePrompt(
    operation: BackupOperation,
    onOpen: (Uri, CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    val waiting = operation as? BackupOperation.NeedsPassphrase ?: return
    var passphrase by remember(waiting) { mutableStateOf("") }
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sealed_backup_open_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FieldSpacing)) {
                Text(stringResource(R.string.sealed_backup_open_text))
                PassphraseField(passphrase, { passphrase = it }, stringResource(R.string.sealed_backup_passphrase), error = null)
            }
        },
        confirmButton = {
            TextButton(onClick = { onOpen(waiting.uri, passphrase.toCharArray()) }, enabled = passphrase.isNotEmpty()) {
                Text(stringResource(R.string.sealed_backup_open_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SealPassphraseDialog(
    onSeal: (CharArray) -> Unit,
    onDismiss: () -> Unit,
    @StringRes message: Int = R.string.sealed_backup_set_text,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val tooShort = first.length < MIN_PASSPHRASE_LENGTH
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sealed_backup_set_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FieldSpacing)) {
                Text(stringResource(message))
                PassphraseField(
                    value = first,
                    onValueChange = { first = it },
                    label = stringResource(R.string.sealed_backup_passphrase),
                    error =
                        stringResource(
                            R.string.sealed_backup_too_short,
                            MIN_PASSPHRASE_LENGTH,
                        ).takeIf { first.isNotEmpty() && tooShort },
                )
                PassphraseField(
                    value = second,
                    onValueChange = { second = it },
                    label = stringResource(R.string.sealed_backup_passphrase_again),
                    error = stringResource(R.string.sealed_backup_mismatch).takeIf { second.isNotEmpty() && second != first },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSeal(first.toCharArray()) }, enabled = !tooShort && second == first) {
                Text(stringResource(R.string.sealed_backup_set_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PassphraseField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: String?,
) {
    // Plain remember, not rememberSaveable: the passphrase never goes into saved instance state.
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.scrobbling_hide_secret else R.string.scrobbling_show_secret))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
