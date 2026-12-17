package io.github.aedev.flow.service

import io.github.aedev.flow.data.lyrics.LyricsLoadPolicy

/** What the music service's song change does with a song's lyrics. */
internal enum class SessionLyricsLoadDecision { EmbeddedOnly, Search, None }

/**
 * How the music service's song change gets a song's lyrics. A device file shows the lyrics it
 * carries; only a file with none falls back to the provider search a streamed song gets, behind
 * that search's own gates.
 */
internal object SessionLyricsLoadPolicy {
    /**
     * The on-demand ruling: a file's search follows the same rule a stream's does
     * ([LyricsLoadPolicy.serviceMayFetch]); a refresh the user asked for ([manualRefresh]) overrides
     * that gate, but no other. Like the ahead-fetch, a file's search also waits for a connection
     * that is online and not being saved, since its own lyrics never cost a fetch; those two
     * network gates hold back only the file's search, never a stream's, whose lookup and whose
     * user-asked refresh run as before. [EmbeddedOnly] comes only for a file whose embedded read
     * found lyrics, and only while its lines can show, as before.
     */
    fun decide(
        isLocal: Boolean,
        hasEmbeddedLyrics: Boolean,
        hasNames: Boolean,
        online: Boolean,
        dataSaving: Boolean,
        onDemand: Boolean,
        showsLines: Boolean,
        manualRefresh: Boolean = false,
    ): SessionLyricsLoadDecision =
        if (isLocal) {
            when {
                !showsLines -> SessionLyricsLoadDecision.None
                hasEmbeddedLyrics -> SessionLyricsLoadDecision.EmbeddedOnly
                !hasNames -> SessionLyricsLoadDecision.None
                !online || dataSaving -> SessionLyricsLoadDecision.None
                manualRefresh -> SessionLyricsLoadDecision.Search
                !LyricsLoadPolicy.serviceMayFetch(onDemand, showsLines) -> SessionLyricsLoadDecision.None
                else -> SessionLyricsLoadDecision.Search
            }
        } else {
            when {
                manualRefresh -> SessionLyricsLoadDecision.Search
                !hasNames -> SessionLyricsLoadDecision.None
                !LyricsLoadPolicy.serviceMayFetch(onDemand, showsLines) -> SessionLyricsLoadDecision.None
                else -> SessionLyricsLoadDecision.Search
            }
        }
}
