package io.github.aedev.flow.ui.components.videoplayer

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog

/**
 * Asks before a video the detector cannot confirm becomes a scrobble. Dismissing is "Not music",
 * so a prompt that goes away never scrobbles by accident. Labels are supplied by the caller so
 * every surface says the same thing from strings.xml.
 */
@Composable
fun ForkScrobblePrompt(
    title: String,
    text: String,
    notMusicLabel: String,
    onScrobbleAsMusic: () -> Unit,
    onNotMusic: () -> Unit,
    modifier: Modifier = Modifier,
    confirmLabel: String = stringResource(R.string.scrobbling_override_video),
) {
    FlowAlertDialog(
        onDismissRequest = onNotMusic,
        modifier = modifier,
        icon = { Icon(Icons.Outlined.MusicNote, contentDescription = null) },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onScrobbleAsMusic) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onNotMusic) { Text(notMusicLabel) } },
    )
}
