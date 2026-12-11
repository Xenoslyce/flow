package io.github.aedev.flow.ui.components.music.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.record.TrackFacts
import io.github.aedev.flow.data.music.record.TrackRecordState
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.music.record.factsWith
import io.github.aedev.flow.ui.components.shared.MarqueeTitleText
import io.github.aedev.flow.ui.components.shared.textLineBone

/**
 * [track] as every surface shows it: its record merged with what it carried. While something is
 * missing and still coming, the song is asked for, and the ask ends when this leaves the screen
 * or the record completes.
 */
@Composable
fun rememberTrackFacts(track: MusicTrack): TrackFacts {
    val observed by remember(track.videoId) { TrackRecords.observe(track.videoId) }
        .collectAsState(initial = TrackRecords.current(track.videoId))
    // collectAsState keeps the last song's record until the new id's flow first emits.
    val record = observed?.takeIf { it.videoId == track.videoId } ?: TrackRecords.current(track.videoId)
    val facts = remember(track, record) { track.factsWith(record) }
    if (facts.state != TrackRecordState.COMPLETE && !facts.settled) {
        DisposableEffect(track) {
            TrackRecords.request(track)
            onDispose { TrackRecords.release(track.videoId) }
        }
    }
    return facts
}

/** The title to show, or null while it is still coming; settled without one, the unknown title. */
@Composable
fun TrackFacts.shownTitle(): String? = title ?: if (settled) stringResource(R.string.fallback_unknown_title) else null

/** The artist to show, or null while it is still coming; settled without one, a dash. */
@Composable
fun TrackFacts.shownArtist(): String? = artist ?: if (settled) stringResource(R.string.value_absent) else null

/**
 * One line of a song's facts: [text] when known, or a bone the height of the line while it is
 * still coming, so the row never changes height when it fills in. Both are the same text node,
 * so a list row filling in never swaps one node for another; a swap while the list was composing
 * a row ahead of the scroll crashed it during a bulk download.
 */
@Composable
fun TrackFactLine(
    text: String?,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    skeletonWidth: Float = 0.5f,
    marquee: Boolean = false,
) {
    val lineModifier = if (text == null) modifier.textLineBone(style = style, widthFraction = skeletonWidth) else modifier
    if (marquee) {
        MarqueeTitleText(
            text = text.orEmpty(),
            style = style,
            color = color,
            fontWeight = fontWeight,
            textAlign = textAlign,
            animate = text != null,
            modifier = lineModifier,
        )
        return
    }
    Text(
        text = text.orEmpty(),
        style = style,
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = lineModifier,
    )
}
