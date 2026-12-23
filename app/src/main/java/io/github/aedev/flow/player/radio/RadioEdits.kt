package io.github.aedev.flow.player.radio

import io.github.aedev.flow.utils.foldForSearch

/**
 * Fork: fan-made edits of a song, which the radio lanes that read uploads (SoundCloud, Bandcamp and
 * YouTube's up next) leave out: an added or extended intro or outro, a "fixed" or edited cut, a
 * transition, mashup or snippet, and a sped up, slowed, reverb, nightcore, 8D or bass boosted copy.
 * A pick may carry a marker the seed's own title carries, so radio from a sped up song still plays
 * sped up songs. Remixes, live takes and covers are recordings of their own and stay; so does a
 * label's radio or clean edit, and a song titled only "Intro" or "Outro".
 */
internal object RadioEdits {
    private val Markers =
        Regex(
            """\b(?:extended|intro|outro|edit|edited|fixed|transition|mash\s*up|snippet|""" +
                """sped\s*up|speed\s*up|slowed|reverb|nightcore|8d|bass\s*boosted|type\s*beat|ai\s*cover|v[2-9])\b""",
        )
    private val LabelEdits = Regex("""\b(?:radio|clean|explicit|dirty|single|album)\s+edit\b""")
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")

    /** Spellings of one marker, settled to one word. */
    private val Same = mapOf("speedup" to "spedup", "edited" to "edit")

    /** The fan-edit markers [title] carries, each as one lowercase word ("spedup"). */
    fun markers(title: String): Set<String> {
        val text = LabelEdits.replace(title.foldForSearch(), " ")
        val found = Markers.findAll(text).map { it.value.replace(NonWord, "").let { word -> Same[word] ?: word } }.toSet()
        if (found.isEmpty()) return found
        // A title that is only a marker ("Intro", "Outro") is an album's own track, not an edit of a song.
        return if (Markers.replace(text, " ").replace(NonWord, "").isEmpty()) emptySet() else found
    }

    /** Whether [title] is a fan edit that [seedTitle] isn't: it carries a marker the seed's title doesn't. */
    fun isEdit(
        title: String,
        seedTitle: String,
    ): Boolean {
        val own = markers(title)
        return own.isNotEmpty() && !markers(seedTitle).containsAll(own)
    }
}
