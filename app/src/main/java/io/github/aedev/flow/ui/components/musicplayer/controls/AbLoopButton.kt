package io.github.aedev.flow.ui.components.musicplayer.controls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.ui.components.musicplayer.common.formatTime

/**
 * The A-B loop between the seek bar's two times: the first tap marks A, the second B and the song
 * then repeats that part, the third stops it. A loop set on another song does not show.
 */
@Composable
fun AbLoopButton(currentVideoId: String?) {
    val loop by EnhancedMusicPlayerManager.abLoop.collectAsStateWithLifecycle()
    val mine = loop?.takeIf { it.videoId == currentVideoId }
    val end = mine?.endMs
    val label =
        when {
            mine == null -> stringResource(R.string.ab_loop_label)
            end == null -> stringResource(R.string.ab_loop_pick_end, formatTime(mine.startMs))
            else -> stringResource(R.string.ab_loop_on, formatTime(mine.startMs), formatTime(end))
        }
    val description =
        stringResource(
            when {
                mine == null -> R.string.ab_loop_cd_start
                end == null -> R.string.ab_loop_cd_end
                else -> R.string.ab_loop_cd_clear
            },
        )
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (mine != null) FontWeight.Bold else FontWeight.Medium,
        color = if (mine != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
        modifier =
            Modifier
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = EnhancedMusicPlayerManager::advanceAbLoop)
                .semantics { contentDescription = description }
                .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
