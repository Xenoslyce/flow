package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.utils.foldForSearch

/**
 * Fork: fan-made edits of a song, which the radio lanes that read uploads (SoundCloud, Bandcamp and
 * YouTube's up next) leave out: an added or extended intro or outro, a "fixed" or edited cut, a
 * transition, mashup or snippet, and an 8D or bass boosted copy. A pick may carry a marker the
 * seed's own title carries, so radio from an extended mix still plays extended mixes. Sped up,
 * slowed, reverb and nightcore versions stay: the listener wants those (Dec 23). So do remixes, live
 * takes and covers, a label's radio or clean edit or extended mix, and an album's own "Intro" or "The Outro".
 */
internal object RadioEdits {
    private val Markers =
        Regex(
            """\b(?:extended|intro|outro|edit|edited|fixed|transition|mash\s*up|snippet|""" +
                """8d|bass\s*boosted|type\s*beat|ai\s*cover|v[2-9])\b""",
        )

    /** A label's own versions: "Radio Edit", "Clean Edit", and a dance label's "Extended Mix" or "Extended Version". */
    private val LabelEdits = Regex("""\b(?:(?:radio|clean|explicit|dirty|single|album)\s+edit|extended\s+(?:mix|version))\b""")

    /** Speed and space edits stay; one named with one, like "Nightcore Edit", is that and not a fan edit. */
    private val SpeedEdits =
        Regex("""\b(?:sped\s*up|speed\s*up|slowed|reverb|nightcore)(?:\s*(?:\+|and|&)\s*(?:sped\s*up|slowed|reverb))*\s+edit\b""")
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")

    /** Words an album's own intro or outro track carries beside the marker. */
    private val AlbumTrackWords = setOf("the", "a", "an", "skit", "interlude", "part", "pt")

    /** Spellings of one marker, settled to one word. */
    private val Same = mapOf("edited" to "edit")

    /** The fan-edit markers [title] carries, each as one lowercase word ("mashup"). */
    fun markers(title: String): Set<String> {
        val text = SpeedEdits.replace(LabelEdits.replace(title.foldForSearch(), " "), " ")
        val found = Markers.findAll(text).map { it.value.replace(NonWord, "").let { word -> Same[word] ?: word } }.toSet()
        if (found.isEmpty()) return found
        // Only a marker ("Intro", "The Outro", "Intro (Skit)") is an album track, not an edit of a song.
        val rest =
            Markers
                .replace(
                    text,
                    " ",
                ).split(NonWord)
                .filter { it.isNotEmpty() && it !in AlbumTrackWords && it.toIntOrNull() == null }
        return if (rest.isEmpty()) emptySet() else found
    }

    /**
     * Whether radio from [seed] keeps an upload titled [title], [seconds] long (0 when unknown): not a
     * fan edit the seed isn't, and not a mix, set or full album when the seed is song-length.
     */
    fun keeps(
        title: String,
        seconds: Int,
        seed: MusicTrack,
    ): Boolean = !isEdit(title, seed.title) && !isLongForm(seconds, seed.duration)

    /**
     * Longer than any song when the seed is a song: a DJ mix, a live set or a full album upload.
     * An unknown length on either side counts as song-length for the seed and as fine for the pick.
     */
    fun isLongForm(
        seconds: Int,
        seedSeconds: Int,
    ): Boolean = seconds > LONG_FORM_SECONDS && seedSeconds <= SONG_SECONDS

    /**
     * YouTube Music's own radio page for [seedTitle], less the video uploads that are fan edits it isn't.
     * A song's own audio stays whatever its title says, so an album's official "Extended Mix" still plays.
     */
    fun page(
        tracks: List<MusicTrack>,
        seedTitle: String,
    ): List<MusicTrack> = tracks.filterNot { it.isVideoSong && isEdit(it.title, seedTitle) }

    /**
     * A radio pool saved by an older build, as it comes back: its fan-edit uploads (SoundCloud, Bandcamp
     * or a video) leave whatever plays now, since the playing song may be one of them. Songs stay.
     */
    fun restoredPool(pool: List<MusicTrack>): List<MusicTrack> =
        pool.filterNot { (it.isVideoSong || ExternalMusicIds.isExternal(it.videoId)) && isEdit(it.title, seedTitle = "") }

    /** Whether [title] is a fan edit that [seedTitle] isn't: it carries a marker the seed's title doesn't. */
    fun isEdit(
        title: String,
        seedTitle: String,
    ): Boolean {
        val own = markers(title)
        return own.isNotEmpty() && !markers(seedTitle).containsAll(own)
    }

    /** Past this many seconds an upload is a mix, set or album, not a song. */
    private const val LONG_FORM_SECONDS = 15 * 60

    /** A seed up to this long is a song, so radio from it plays songs. */
    private const val SONG_SECONDS = 10 * 60
}
