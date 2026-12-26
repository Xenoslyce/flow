package io.github.aedev.flow.ui.components.musicplayer.queue

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioLeanKind
import io.github.aedev.flow.player.radio.RadioMonths
import io.github.aedev.flow.player.radio.RadioNote
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy

/**
 * A radio song's "why is this playing" line: the source and the signal that picked it, what it
 * started from, and the copy that plays when another source had a better one.
 */
@Composable
internal fun radioWhyLabel(why: RadioWhy): String {
    val lane = stringResource(if (why.fromDownload) R.string.radio_lane_downloads else why.lane.labelRes)
    val picked =
        when {
            why.leanedOn != null && why.about.isNotBlank() -> {
                stringResource(why.leanedOn.phrase, lane, why.about)
            }

            why.signal == RadioSignal.STATION && why.about.isNotBlank() -> {
                stringResource(R.string.radio_why_station_from, why.about)
            }

            why.signal == RadioSignal.STATION -> {
                stringResource(R.string.radio_why_station)
            }

            why.signal == RadioSignal.THIS_HOUR -> {
                stringResource(R.string.radio_why_this_hour, lane)
            }

            why.signal == RadioSignal.LAST_YEAR -> {
                stringResource(R.string.radio_why_last_year, lane)
            }

            why.signal == RadioSignal.FADED -> {
                stringResource(R.string.radio_why_faded, lane)
            }

            why.signal == RadioSignal.MONTH_TOP && why.about.isNotBlank() -> {
                stringResource(R.string.radio_why_month_top, lane, RadioMonths.name(why.about))
            }

            why.about.isBlank() -> {
                lane
            }

            // Fork: an echo from the album is said as one.
            why.signal == RadioSignal.TITLE_ECHO && why.echoInAlbum -> {
                stringResource(R.string.radio_why_album_echo, lane, why.about)
            }

            else -> {
                stringResource(why.signal.phrase, lane, why.about)
            }
        }
    val copied = why.playedFrom?.let { stringResource(R.string.radio_why_with_copy, picked, stringResource(it.copyLabel)) } ?: picked
    val note = why.note?.let { radioNoteText(it, why.noteAbout) }?.takeIf(String::isNotEmpty) ?: return copied
    return stringResource(R.string.radio_why_with_copy, copied, note)
}

/** The note beside a radio song's reason: what Flow knows of the song or its artists. */
@Composable
private fun radioNoteText(
    note: RadioNote,
    about: String,
): String =
    when (note) {
        RadioNote.SHARED_GUEST -> stringResource(R.string.radio_note_shared_guest, about)
        RadioNote.BACK_AGAIN -> stringResource(R.string.radio_note_back_again)
        RadioNote.ON_REPEAT -> about.toIntOrNull()?.let { pluralStringResource(R.plurals.radio_note_on_repeat, it, it) }.orEmpty()
        RadioNote.NEW_FROM_LIKED -> stringResource(R.string.radio_note_new_from_liked)
        RadioNote.NEW_TO_YOU -> stringResource(R.string.radio_note_new_to_you)
        RadioNote.NEW_ARTIST -> stringResource(R.string.radio_note_new_artist)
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
            RadioLane.LISTENING -> R.string.radio_lane_listening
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
            RadioLane.LISTENING -> R.string.radio_copy_listening
        }

/** Fork: the reason for a song that follows one the listener chose themself. */
@get:StringRes
private val RadioLeanKind.phrase: Int
    get() =
        when (this) {
            RadioLeanKind.ADDED -> R.string.radio_why_you_added
            RadioLeanKind.REPLAYED -> R.string.radio_why_you_replayed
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
            RadioSignal.PLAYED_AFTER -> R.string.radio_why_played_after
            RadioSignal.PLAYED_WITH -> R.string.radio_why_played_with
            RadioSignal.SAME_YEAR -> R.string.radio_why_same_year
            RadioSignal.TITLE_ECHO -> R.string.radio_why_title_echo
            RadioSignal.COVER_COLOUR -> R.string.radio_why_cover_colour
            RadioSignal.THIS_HOUR -> R.string.radio_why_this_hour
            RadioSignal.MONTH_TOP -> R.string.radio_why_month_top
            RadioSignal.LAST_YEAR -> R.string.radio_why_last_year
            RadioSignal.FADED -> R.string.radio_why_faded
            RadioSignal.SAME_DECADE -> R.string.radio_why_same_decade
        }
