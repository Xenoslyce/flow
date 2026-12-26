package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.FlowSwitch
import io.github.aedev.flow.ui.screens.settings.taste.FlowDjViewModel
import io.github.aedev.flow.ui.screens.settings.taste.voiceName

/** The queue's Endless radio switch. */
@Composable
internal fun EndlessRadioRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    QueueSwitchRow(
        icon = Icons.Rounded.Sensors,
        title = stringResource(R.string.music_endless_radio_title),
        detail = null,
        checked = enabled,
        onToggle = onToggle,
        modifier = modifier.padding(top = 10.dp),
    )
}

/** Fork (Milestone 2): the Flow DJ's switch, right under Endless radio, with the voice it talks in. */
@Composable
internal fun FlowDjQueueRow(modifier: Modifier = Modifier) {
    val model: FlowDjViewModel = hiltViewModel()
    val on by model.on.collectAsState()
    val voice by model.voice.collectAsState()
    QueueSwitchRow(
        icon = Icons.Rounded.RecordVoiceOver,
        title = stringResource(R.string.dj_title),
        detail = voiceName(voice),
        checked = on,
        onToggle = model::set,
        modifier = modifier,
    )
}

@Composable
private fun QueueSwitchRow(
    icon: ImageVector,
    title: String,
    detail: String?,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable { onToggle(!checked) }
                .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        detail?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowSwitch(checked = checked, onCheckedChange = onToggle)
    }
}
