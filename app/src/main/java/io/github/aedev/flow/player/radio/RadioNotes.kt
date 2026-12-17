package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.RadioSongMemory
import kotlinx.coroutines.CancellationException

/**
 * Fork: a second reason beside a radio song's own, from what Flow knows on the phone. Each kind
 * follows what music services and recommender research explain songs by:
 * - [SHARED_GUEST]: a path through an artist both songs credit, the knowledge-graph explanation
 *   of Afchar et al., "Explainability in Music Recommender Systems" (AI Magazine, 2022)
 * - [BACK_AGAIN] and [ON_REPEAT]: repeat listening, a quarter of all plays in Jannach, Kamehkhosh
 *   and Lerche (SAC 2017), YouTube Music's "Familiar" queue filter
 * - [NEW_TO_YOU], [NEW_FROM_LIKED] and [NEW_ARTIST]: novelty against familiarity (Schedl et al.,
 *   "Current Challenges and Visions in Music Recommender Systems Research", 2018), YouTube Music's
 *   "Discover" filter and ListenBrainz radio's unlistened mode, and "because you like this artist"
 */
enum class RadioNote {
    SHARED_GUEST,
    BACK_AGAIN,
    ON_REPEAT,
    NEW_FROM_LIKED,
    NEW_TO_YOU,
    NEW_ARTIST,
}

internal object RadioNotes {
    /** Plays that make a song one the listener knows well. */
    const val REPEAT_MIN_PLAYS = 5

    /** Plays that make a song one worth saying is back. */
    const val BACK_MIN_PLAYS = 3

    /** How long a known song has to rest to count as back. */
    const val BACK_AFTER_MS = 30L * 24 * 60 * 60 * 1000

    private val BracketedGuest = Regex("""[(\[]\s*(?:feat\.?|ft\.?|featuring|with)\s+([^)\]]+)[)\]]""", RegexOption.IGNORE_CASE)
    private val BareGuest = Regex("""\s(?:feat\.?|ft\.?|featuring)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val NameSplit = Regex("""\s*(?:,|;|&|/|\+|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

    /** [picks] with a note each where Flow has one, measured against [seed], the song the radio follows. */
    fun noted(
        picks: List<RadioPick>,
        seed: MusicTrack?,
        memory: Map<String, RadioSongMemory>,
        nowMs: Long,
    ): List<RadioPick> =
        picks.map { pick ->
            val (note, about) = note(pick, seed, memory[pick.track.videoId], nowMs) ?: return@map pick
            pick.copy(why = pick.why.copy(note = note, noteAbout = about))
        }

    fun note(
        pick: RadioPick,
        seed: MusicTrack?,
        memory: RadioSongMemory?,
        nowMs: Long,
    ): Pair<RadioNote, String>? {
        seed?.let { sharedGuest(pick.track, it) }?.let { return RadioNote.SHARED_GUEST to it }
        val known = memory ?: return null
        val ownMusic = pick.why.lane == RadioLane.FILES || pick.why.lane == RadioLane.LISTENING
        val restedMs: Long = if (known.lastPlayedAtById > 0L) nowMs - known.lastPlayedAtById else 0L
        return when {
            known.playsById >= BACK_MIN_PLAYS && restedMs >= BACK_AFTER_MS -> {
                RadioNote.BACK_AGAIN to ""
            }

            known.playsById >= REPEAT_MIN_PLAYS -> {
                RadioNote.ON_REPEAT to known.playsById.toString()
            }

            // Folded plays still silence a novelty note; only exact-id plays may make a claim.
            known.plays > 0 || known.playsById > 0 || ownMusic -> {
                null
            }

            known.likedArtistById -> {
                RadioNote.NEW_FROM_LIKED to ""
            }

            known.knownArtist -> {
                RadioNote.NEW_TO_YOU to ""
            }

            else -> {
                RadioNote.NEW_ARTIST to ""
            }
        }
    }

    /**
     * An artist [pick] and [seed] both credit, as [pick] spells it, when that artist is not simply
     * both songs' own: "Miguel" when the radio follows Power Trip and plays a Miguel song.
     */
    fun sharedGuest(
        pick: MusicTrack,
        seed: MusicTrack,
    ): String? {
        val seedNames = names(seed)
        val pickNames = names(pick)
        if (pickNames.isEmpty() || seedNames.isEmpty() || pickNames.first().first == seedNames.first().first) return null
        val seedKeys = seedNames.mapTo(HashSet()) { it.first }
        return pickNames.firstOrNull { it.first in seedKeys }?.second
    }

    /** Every artist [track] credits, by [SongIdentity.nameKey] and as written, its own artist first. */
    private fun names(track: MusicTrack): List<Pair<String, String>> {
        val written = ArrayList<String>()
        (track.artists.map { it.name } + track.artist).forEach { written += it.split(NameSplit) }
        BracketedGuest.findAll(track.title).forEach { written += it.groupValues[1].split(NameSplit) }
        if (BracketedGuest.find(track.title) == null) {
            BareGuest.find(track.title)?.let { written += it.groupValues[1].split(NameSplit) }
        }
        return written
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map { SongIdentity.nameKey(it) to it }
            .filter { it.first.isNotEmpty() }
            .distinctBy { it.first }
    }
}

/** [picks]' reasons, each with a note from what Flow remembers of its song, after [seed]. */
internal suspend fun MusicBrainEngine.radioReasons(
    picks: List<RadioPick>,
    seed: MusicTrack?,
): Map<String, RadioWhy> {
    val memory =
        try {
            radioMemory(picks.map { it.track })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap()
        }
    return RadioNotes.noted(picks, seed, memory, System.currentTimeMillis()).associate { it.track.videoId to it.why }
}
