package io.github.aedev.flow.player.dj

import io.github.aedev.flow.R
import io.github.aedev.flow.player.radio.RadioLeanKind
import io.github.aedev.flow.player.radio.RadioNote
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy

/** One sentence of a DJ break: a string resource and its arguments, or a plural with its count. */
internal data class DjSentence(
    val res: Int,
    val args: List<Any> = emptyList(),
    val plural: Boolean = false,
)

/**
 * Fork (Milestone 2): what the Flow DJ says between two radio songs. It names the song that ended and the one starting,
 * then gives the one reason Flow already shows for the new song, said the way a person would: the note about the song
 * itself when there is one (new to you, back again, on repeat), else what you did (added, replayed), else where it came
 * from. Nothing is invented: a song with no reason gets none.
 */
internal object FlowDjLines {
    fun lines(
        endedTitle: String,
        endedArtist: String,
        title: String,
        artist: String,
        why: RadioWhy?,
    ): List<DjSentence> {
        val out = ArrayList<DjSentence>(3)
        if (endedTitle.isNotBlank()) {
            out +=
                if (endedArtist.isBlank()) {
                    DjSentence(R.string.dj_that_was_untitled_artist, listOf(endedTitle))
                } else {
                    DjSentence(R.string.dj_that_was, listOf(endedTitle, endedArtist))
                }
        }
        out +=
            if (artist.isBlank()) {
                DjSentence(R.string.dj_up_next_untitled_artist, listOf(title))
            } else {
                DjSentence(R.string.dj_up_next, listOf(title, artist))
            }
        why?.let(::reason)?.let { out += it }
        return out
    }

    /**
     * [line] with names in capitals written the usual way ("SOPHIE" as "Sophie"), so a voice says the name rather than
     * guessing a word or spelling it out. Capitals with no vowel ("MGMT") are initials and stay as they are.
     */
    fun speakable(line: String): String =
        CAPITALS.replace(line) { match ->
            val word = match.value
            if (word.any { it in VOWELS }) word.lowercase().replaceFirstChar { it.titlecase() } else word
        }

    private val CAPITALS = Regex("\\b[A-Z]{4,}\\b")
    private const val VOWELS = "AEIOUY"

    fun reason(why: RadioWhy): DjSentence? {
        val about = why.about.trim()
        val noteAbout = why.noteAbout.trim()
        when (why.note) {
            RadioNote.SHARED_GUEST -> {
                if (noteAbout.isNotEmpty()) return DjSentence(R.string.dj_note_shared_guest, listOf(noteAbout))
            }

            RadioNote.BACK_AGAIN -> {
                return DjSentence(R.string.dj_note_back_again)
            }

            RadioNote.ON_REPEAT -> {
                noteAbout.toIntOrNull()?.let {
                    return DjSentence(
                        R.plurals.dj_note_on_repeat,
                        listOf(it),
                        plural = true,
                    )
                }
            }

            RadioNote.NEW_FROM_LIKED -> {
                return DjSentence(R.string.dj_note_new_from_liked)
            }

            RadioNote.NEW_TO_YOU -> {
                return DjSentence(R.string.dj_note_new_to_you)
            }

            RadioNote.NEW_ARTIST -> {
                return DjSentence(R.string.dj_note_new_artist)
            }

            null -> {
                Unit
            }
        }
        if (about.isEmpty()) return if (why.signal == RadioSignal.THIS_HOUR) DjSentence(R.string.dj_why_this_hour) else null
        when (why.leanedOn) {
            RadioLeanKind.ADDED -> return DjSentence(R.string.dj_why_you_added, listOf(about))
            RadioLeanKind.REPLAYED -> return DjSentence(R.string.dj_why_you_replayed, listOf(about))
            null -> Unit
        }
        return when (why.signal) {
            RadioSignal.PLAYED_AFTER -> DjSentence(R.string.dj_why_played_after, listOf(about))
            RadioSignal.PLAYED_WITH -> DjSentence(R.string.dj_why_played_with, listOf(about))
            RadioSignal.SAME_ARTIST, RadioSignal.ARTIST -> DjSentence(R.string.dj_why_more_from, listOf(about))
            RadioSignal.STATION -> DjSentence(R.string.dj_why_station, listOf(about))
            RadioSignal.THIS_HOUR -> DjSentence(R.string.dj_why_this_hour)
            RadioSignal.SAME_YEAR -> DjSentence(R.string.dj_why_same_year, listOf(about))
            else -> null
        }
    }
}
