package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy

/**
 * A radio song's "why is this playing" line: the source and the signal that picked it, what it
 * started from, and the copy that plays when another source had a better one.
 */
@Composable
internal fun radioWhyLabel(why: RadioWhy): String {
    val lane = stringResource(why.lane.labelRes)
    val picked =
        when {
            why.signal == RadioSignal.STATION && why.about.isNotBlank() -> stringResource(R.string.radio_why_station_from, why.about)
            why.signal == RadioSignal.STATION -> stringResource(R.string.radio_why_station)
            why.about.isBlank() -> lane
            else -> stringResource(why.signal.phrase, lane, why.about)
        }
    val copy = why.playedFrom ?: return picked
    return stringResource(R.string.radio_why_with_copy, picked, stringResource(copy.copyLabel))
}

/** A radio source's name, as the queue's reasons and the radio dials show it. */
@get:StringRes
internal val RadioLane.labelRes: Int
    get() =
        when (this) {
            RadioLane.YOUTUBE_MUSIC -> R.string.radio_lane_youtube_music
            RadioLane.YOUTUBE_VIDEO -> R.string.radio_lane_youtube_video
            RadioLane.FILES -> R.string.radio_lane_files
            RadioLane.SOUNDCLOUD -> R.string.radio_lane_soundcloud
            RadioLane.BANDCAMP -> R.string.radio_lane_bandcamp
        }

@get:StringRes
private val RadioLane.copyLabel: Int
    get() =
        when (this) {
            RadioLane.YOUTUBE_MUSIC -> R.string.radio_copy_youtube_music
            RadioLane.YOUTUBE_VIDEO -> R.string.radio_copy_youtube_video
            RadioLane.FILES -> R.string.radio_copy_files
            RadioLane.SOUNDCLOUD -> R.string.radio_copy_soundcloud
            RadioLane.BANDCAMP -> R.string.radio_copy_bandcamp
        }

@get:StringRes
private val RadioSignal.phrase: Int
    get() =
        when (this) {
            RadioSignal.RADIO -> R.string.radio_why_radio
            RadioSignal.STATION -> R.string.radio_why_station_from
            RadioSignal.UP_NEXT -> R.string.radio_why_up_next
            RadioSignal.SAME_ARTIST -> R.string.radio_why_same_artist
            RadioSignal.SAME_ALBUM -> R.string.radio_why_same_album
            RadioSignal.SAME_GENRE -> R.string.radio_why_same_genre
            RadioSignal.RELATED -> R.string.radio_why_related
            RadioSignal.RECOMMENDED -> R.string.radio_why_recommended
            RadioSignal.ARTIST -> R.string.radio_why_artist
        }
