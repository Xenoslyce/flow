package io.github.aedev.flow.ui.screens.settings.playback

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioScore
import io.github.aedev.flow.player.radio.RadioScoreboard
import io.github.aedev.flow.player.radio.RadioShares
import io.github.aedev.flow.player.radio.RadioSource
import io.github.aedev.flow.ui.components.musicplayer.queue.labelRes
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.utils.rememberDocumentPickerAvailable
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

private val DialSpacing = 4.dp

/**
 * The radio dials: one slider per source, each saved when its drag ends. A dial at 0 turns that
 * source's radio off; the rest are weights, so 6 and 2 mean three songs from the first for each
 * one from the second.
 */
@Composable
internal fun RadioMixDialog(
    shares: RadioShares,
    scores: List<RadioScore>,
    onChange: (RadioShares) -> Unit,
    onDismiss: () -> Unit,
    onSaveLog: suspend (Uri) -> Boolean = { false },
) {
    val canPick = rememberDocumentPickerAvailable()
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val saveLog =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
            if (uri != null) scope.launch { saved = onSaveLog(uri) }
        }
    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.settings_radio_mix_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(DialSpacing),
            ) {
                Text(
                    text = stringResource(R.string.settings_radio_mix_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                RadioLane.entries.forEach { lane ->
                    RadioDial(lane, shares.of(lane)) { onChange(shares.with(lane, it)) }
                }
                RadioScores(scores)
                // Fork (Dec 28): the radio log, saved where the listener picks, so they can send what their radios did.
                if (canPick) {
                    TextButton(onClick = { saveLog.launch("flow_radio_log_${LocalDate.now()}.jsonl") }) {
                        Text(stringResource(R.string.radio_log_save))
                    }
                }
                saved?.let {
                    Text(
                        text = stringResource(if (it) R.string.radio_log_saved else R.string.radio_log_save_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
        dismissButton = {
            TextButton(onClick = { onChange(RadioShares()) }) { Text(stringResource(R.string.settings_radio_mix_reset)) }
        },
    )
}

@Composable
private fun RadioDial(
    lane: RadioLane,
    share: Int,
    onCommit: (Int) -> Unit,
) {
    var draft by remember(share) { mutableFloatStateOf(share.toFloat()) }
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = stringResource(lane.labelRes), style = MaterialTheme.typography.labelLarge)
            Text(
                text = if (draft.roundToInt() == 0) stringResource(R.string.off) else draft.roundToInt().toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft.roundToInt()) },
            valueRange = 0f..RadioShares.MAX.toFloat(),
            steps = RadioShares.MAX - 1,
        )
    }
}

/**
 * Fork (Dec 27): how each source did with the listener, each against YouTube Music's own radio: the songs it brought and the
 * share skipped. A source that loses says so, because the radio then plays it half as often ([RadioScoreboard]).
 */
@Composable
private fun RadioScores(scores: List<RadioScore>) {
    val shown = scores.filter { it.songs >= 1.0 }
    if (shown.isEmpty()) return
    val board = shown.associateBy { it.source }
    Text(
        text = stringResource(R.string.radio_score_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = ScoreGap),
    )
    Text(
        text = stringResource(R.string.radio_score_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    shown.forEach { score ->
        val line =
            when {
                !RadioScoreboard.loses(board, score.source) -> R.string.radio_score_line
                score.source == RadioSource.YOUTUBE_MUSIC_RAISED -> R.string.radio_score_line_kept_order
                score.source == RadioSource.STATION -> R.string.radio_score_line
                else -> R.string.radio_score_line_losing
            }
        Text(
            text =
                stringResource(
                    line,
                    stringResource(score.source.labelRes),
                    score.songs.roundToInt(),
                    (score.skipRate * PERCENT).roundToInt(),
                ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private val RadioSource.labelRes: Int
    get() =
        when (this) {
            RadioSource.YOUTUBE_MUSIC -> R.string.radio_source_youtube_music
            RadioSource.YOUTUBE_MUSIC_RAISED -> R.string.radio_source_raised
            RadioSource.STATION -> R.string.radio_source_station
            RadioSource.YOUTUBE_VIDEO -> RadioLane.YOUTUBE_VIDEO.labelRes
            RadioSource.FILES -> RadioLane.FILES.labelRes
            RadioSource.SOUNDCLOUD -> RadioLane.SOUNDCLOUD.labelRes
            RadioSource.BANDCAMP -> RadioLane.BANDCAMP.labelRes
            RadioSource.LISTENING -> RadioLane.LISTENING.labelRes
        }

private val ScoreGap = 12.dp
private const val PERCENT = 100

/** The dials in one line: each source that is on, with its share. */
@Composable
internal fun radioMixLabel(shares: RadioShares): String {
    val on = RadioLane.entries.filter { shares.of(it) > 0 }.sortedByDescending(shares::of)
    if (on.isEmpty()) return stringResource(R.string.settings_radio_mix_youtube_only)
    return on.map { stringResource(R.string.settings_radio_mix_share, stringResource(it.labelRes), shares.of(it)) }.joinToString(", ")
}
