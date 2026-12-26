package io.github.aedev.flow.player.dj

import io.github.aedev.flow.R
import io.github.aedev.flow.player.radio.RadioLeanKind
import io.github.aedev.flow.player.radio.RadioMonths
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
 * then says why the new song is there, the way a person would: what you did (added, replayed) or the link the radio
 * followed (played after, same year, a past month's favourite, a word in its name), and what Flow knows of the song
 * itself (new to you, back again, on repeat). It can add that a run of new songs is going, or that the song plays from
 * your downloads. Nothing is invented: every reason is one the radio already shows, and a song with none gets none.
 *
 * [lines]' seed picks among a few ways of saying each part, so breaks don't all sound alike; one seed always says the
 * same thing, so a break made ahead matches the one played. Seed 0 is the plain wording.
 */
internal object FlowDjLines {
    fun lines(
        endedTitle: String,
        endedArtist: String,
        title: String,
        artist: String,
        why: RadioWhy?,
        seed: Int = 0,
        newRun: Int = 0,
    ): List<DjSentence> {
        val say = Say(seed)
        val out = ArrayList<DjSentence>(5)
        // One break in four goes straight to the next song, so the DJ doesn't always recap.
        if (endedTitle.isNotBlank() && (seed == 0 || say.index(SKIP_OPENER, OPENER_SALT) != 0)) {
            out +=
                if (endedArtist.isBlank()) {
                    DjSentence(say.of(THAT_WAS_UNTITLED, OPENER_SALT), listOf(endedTitle))
                } else {
                    DjSentence(say.of(THAT_WAS, OPENER_SALT), listOf(endedTitle, endedArtist))
                }
        }
        out +=
            if (artist.isBlank()) {
                DjSentence(say.of(UP_NEXT_UNTITLED, NEXT_SALT), listOf(title))
            } else {
                DjSentence(say.of(UP_NEXT, NEXT_SALT), listOf(title, artist))
            }
        if (why == null) return out
        val link = link(why, say) ?: extra(why, say)
        link?.let { out += it }
        // A faded favourite is already said to be back; the note would say it twice.
        val sameAsLink = link != null && why.signal == RadioSignal.FADED && why.note == RadioNote.BACK_AGAIN
        if (!sameAsLink) note(why, say)?.let { out += it }
        if (newRun >= NEW_RUN_MIN) out += DjSentence(R.plurals.dj_new_run, listOf(newRun), plural = true)
        if (why.fromDownload && seed != 0 && say.index(DOWNLOAD_EVERY, DOWNLOAD_SALT) == 0) {
            out += DjSentence(R.string.dj_from_downloads)
        }
        return out
    }

    /** Whether [why] marks a song new to the listener, for counting a run of new songs. */
    fun isNew(why: RadioWhy?): Boolean = why?.note in NEW_NOTES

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

    /** The one reason a break gives in its plain wording: the song's own note first, else what you did or the link. */
    fun reason(why: RadioWhy): DjSentence? = note(why, Say(0)) ?: link(why, Say(0))

    /** What Flow knows of the song itself, beside why it came. */
    private fun note(
        why: RadioWhy,
        say: Say,
    ): DjSentence? {
        val about = why.noteAbout.trim()
        return when (why.note) {
            RadioNote.SHARED_GUEST -> about.takeIf(String::isNotEmpty)?.let { DjSentence(say.of(SHARED_GUEST, NOTE_SALT), listOf(it)) }
            RadioNote.BACK_AGAIN -> DjSentence(say.of(BACK_AGAIN, NOTE_SALT))
            RadioNote.ON_REPEAT -> about.toIntOrNull()?.let { DjSentence(R.plurals.dj_note_on_repeat, listOf(it), plural = true) }
            RadioNote.NEW_FROM_LIKED -> DjSentence(say.of(NEW_FROM_LIKED, NOTE_SALT))
            RadioNote.NEW_TO_YOU -> DjSentence(say.of(NEW_TO_YOU, NOTE_SALT))
            RadioNote.NEW_ARTIST -> DjSentence(say.of(NEW_ARTIST, NOTE_SALT))
            null -> null
        }
    }

    /** What you did that brought the song, or the link from your listening the radio followed. */
    private fun link(
        why: RadioWhy,
        say: Say,
    ): DjSentence? {
        val about = why.about.trim()
        if (about.isNotEmpty()) {
            when (why.leanedOn) {
                RadioLeanKind.ADDED -> return DjSentence(say.of(YOU_ADDED, LINK_SALT), listOf(about))
                RadioLeanKind.REPLAYED -> return DjSentence(say.of(YOU_REPLAYED, LINK_SALT), listOf(about))
                null -> Unit
            }
        }
        val options =
            when (why.signal) {
                RadioSignal.THIS_HOUR -> return DjSentence(say.of(THIS_HOUR, LINK_SALT))
                RadioSignal.LAST_YEAR -> return DjSentence(say.of(LAST_YEAR, LINK_SALT))
                RadioSignal.FADED -> return DjSentence(say.of(FADED, LINK_SALT))
                RadioSignal.PLAYED_AFTER -> PLAYED_AFTER
                RadioSignal.PLAYED_WITH -> PLAYED_WITH
                RadioSignal.SAME_ARTIST, RadioSignal.ARTIST -> MORE_FROM
                RadioSignal.STATION -> STATION
                RadioSignal.SAME_YEAR -> SAME_YEAR
                RadioSignal.SAME_DECADE -> SAME_DECADE
                RadioSignal.MONTH_TOP -> MONTH_TOP
                else -> return null
            }
        if (about.isEmpty()) return null
        val subject = if (why.signal == RadioSignal.MONTH_TOP) RadioMonths.name(about) else about
        return DjSentence(say.of(options, LINK_SALT), listOf(subject))
    }

    /** The looser links and the sources' own lists, said when there is no closer reason. */
    private fun extra(
        why: RadioWhy,
        say: Say,
    ): DjSentence? {
        val about = why.about.trim().takeIf(String::isNotEmpty) ?: return null
        val options =
            when (why.signal) {
                RadioSignal.TITLE_ECHO -> if (why.echoInAlbum) ALBUM_ECHO else TITLE_ECHO
                RadioSignal.COVER_COLOUR -> COVER_COLOUR
                RadioSignal.SAME_ALBUM -> SAME_ALBUM
                RadioSignal.SAME_GENRE -> SAME_GENRE
                RadioSignal.RADIO -> RADIO
                RadioSignal.UP_NEXT -> YOUTUBE_UP_NEXT
                RadioSignal.RELATED -> RELATED
                RadioSignal.RECOMMENDED -> RECOMMENDED
                else -> return null
            }
        return DjSentence(say.of(options, LINK_SALT), listOf(about))
    }

    /** Picks one way of saying a part from a seed; seed 0 always takes the first, the plain wording. */
    private class Say(
        private val seed: Int,
    ) {
        fun index(
            count: Int,
            salt: Int,
        ): Int = if (seed == 0) 0 else Math.floorMod(seed * MIX + salt * SALT_MIX, count)

        fun of(
            options: IntArray,
            salt: Int,
        ): Int = options[index(options.size, salt)]
    }

    private const val MIX = 0x45D9F3B
    private const val SALT_MIX = 0x119DE1F3
    private const val OPENER_SALT = 1
    private const val NEXT_SALT = 2
    private const val LINK_SALT = 3
    private const val NOTE_SALT = 4
    private const val DOWNLOAD_SALT = 5
    private const val SKIP_OPENER = 4
    private const val DOWNLOAD_EVERY = 3

    /** New songs in a row before the DJ says so. */
    const val NEW_RUN_MIN = 3

    private val NEW_NOTES = setOf(RadioNote.NEW_TO_YOU, RadioNote.NEW_ARTIST, RadioNote.NEW_FROM_LIKED)

    private val THAT_WAS = intArrayOf(R.string.dj_that_was, R.string.dj_that_was_2, R.string.dj_that_was_3)
    private val THAT_WAS_UNTITLED = intArrayOf(R.string.dj_that_was_untitled_artist, R.string.dj_that_was_untitled_artist_2)
    private val UP_NEXT = intArrayOf(R.string.dj_up_next, R.string.dj_up_next_2, R.string.dj_up_next_3, R.string.dj_up_next_4)
    private val UP_NEXT_UNTITLED =
        intArrayOf(R.string.dj_up_next_untitled_artist, R.string.dj_up_next_untitled_artist_2, R.string.dj_up_next_untitled_artist_3)
    private val SHARED_GUEST = intArrayOf(R.string.dj_note_shared_guest, R.string.dj_note_shared_guest_2)
    private val BACK_AGAIN = intArrayOf(R.string.dj_note_back_again, R.string.dj_note_back_again_2)
    private val NEW_FROM_LIKED = intArrayOf(R.string.dj_note_new_from_liked, R.string.dj_note_new_from_liked_2)
    private val NEW_TO_YOU = intArrayOf(R.string.dj_note_new_to_you, R.string.dj_note_new_to_you_2, R.string.dj_note_new_to_you_3)
    private val NEW_ARTIST = intArrayOf(R.string.dj_note_new_artist, R.string.dj_note_new_artist_2)
    private val YOU_ADDED = intArrayOf(R.string.dj_why_you_added, R.string.dj_why_you_added_2)
    private val YOU_REPLAYED = intArrayOf(R.string.dj_why_you_replayed, R.string.dj_why_you_replayed_2)
    private val PLAYED_AFTER = intArrayOf(R.string.dj_why_played_after, R.string.dj_why_played_after_2)
    private val PLAYED_WITH = intArrayOf(R.string.dj_why_played_with, R.string.dj_why_played_with_2)
    private val MORE_FROM = intArrayOf(R.string.dj_why_more_from, R.string.dj_why_more_from_2, R.string.dj_why_more_from_3)
    private val STATION = intArrayOf(R.string.dj_why_station, R.string.dj_why_station_2)
    private val THIS_HOUR = intArrayOf(R.string.dj_why_this_hour, R.string.dj_why_this_hour_2)
    private val SAME_YEAR = intArrayOf(R.string.dj_why_same_year, R.string.dj_why_same_year_2)
    private val SAME_DECADE = intArrayOf(R.string.dj_why_same_decade, R.string.dj_why_same_decade_2)
    private val MONTH_TOP = intArrayOf(R.string.dj_why_month_top, R.string.dj_why_month_top_2)
    private val LAST_YEAR = intArrayOf(R.string.dj_why_last_year, R.string.dj_why_last_year_2)
    private val FADED = intArrayOf(R.string.dj_why_faded, R.string.dj_why_faded_2)
    private val TITLE_ECHO = intArrayOf(R.string.dj_why_title_echo)
    private val ALBUM_ECHO = intArrayOf(R.string.dj_why_album_echo)
    private val COVER_COLOUR = intArrayOf(R.string.dj_why_cover_colour)
    private val SAME_ALBUM = intArrayOf(R.string.dj_why_same_album)
    private val SAME_GENRE = intArrayOf(R.string.dj_why_same_genre, R.string.dj_why_same_genre_2)
    private val RADIO = intArrayOf(R.string.dj_why_radio)
    private val YOUTUBE_UP_NEXT = intArrayOf(R.string.dj_why_youtube_up_next)
    private val RELATED = intArrayOf(R.string.dj_why_related)
    private val RECOMMENDED = intArrayOf(R.string.dj_why_recommended)
}
