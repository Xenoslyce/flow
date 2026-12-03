package io.github.aedev.flow.ui.components.lyrics

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.data.lyrics.LyricsEntry
import io.github.aedev.flow.data.lyrics.karaoke.KaraokeHighlighter

private val ProgressMaxWidth = 96.dp
private val ProgressTopPadding = 4.dp

/**
 * The word being sung, shown as a determinate Material 3 progress indicator beneath its line.
 * The host's position provider carries the user's sync offset and is backed by the lyrics panel's
 * own position snapshot, so this follows the existing cadence and starts no frame loop or clock.
 */
@Composable
internal fun KaraokeWordProgress(
    entry: LyricsEntry,
    positionProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    if (entry.words.isNullOrEmpty()) return
    val position = positionProvider()
    val progress =
        remember(entry, position) {
            KaraokeHighlighter
                .at(listOf(entry), position)
                ?.activeWord
                ?.progress ?: 0f
        }
    LinearProgressIndicator(
        progress = { progress },
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        modifier =
            modifier
                .fillMaxWidth(0.6f)
                .widthIn(max = ProgressMaxWidth)
                .padding(top = ProgressTopPadding),
    )
}
