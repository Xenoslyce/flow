package io.github.aedev.flow.data.scrobble.normalize

/** User-editable lists the normalizer consults. They are data only: no keys, no storage. */
data class ScrobbleLists(
    /** Spelling to canonical name. Used to recognise an artist, never to rename one here. */
    val canon: Map<String, String> = emptyMap(),
    /** Names with "&" or "," that stay intact. */
    val jointActs: Set<String> = emptySet(),
    /** Real artists that must never be renamed, merged or treated as junk. */
    val protect: Set<String> = emptySet(),
    /** Names that are definitely not artists. */
    val notArtists: Set<String> = emptySet(),
) {
    companion object {
        val EMPTY = ScrobbleLists()
    }
}
