package io.github.aedev.flow.service

import io.github.aedev.flow.data.localmedia.LocalMediaIds

/**
 * Whether the next song's lyrics are worth fetching before it starts. Skipped songs cost one lookup
 * each, so this needs a network that isn't being saved, and a phone that is the one playing. A device
 * file with lyrics of its own never costs a lookup, so it is fetched ahead only when it has none and
 * the load policy would search it. Fetching ahead only warms the cache, so that ruling runs with
 * lines showing and on demand off; the current song's own search has applied its gates already.
 */
internal fun shouldFetchLyricsAhead(
    currentId: String,
    nextId: String?,
    nextHasNames: Boolean,
    nextHasEmbeddedLyrics: Boolean,
    online: Boolean,
    dataSaving: Boolean,
    playingElsewhere: Boolean,
): Boolean {
    if (nextId.isNullOrBlank() || nextId == currentId || playingElsewhere) return false
    return if (LocalMediaIds.isLocal(nextId)) {
        SessionLyricsLoadPolicy.decide(
            isLocal = true,
            hasEmbeddedLyrics = nextHasEmbeddedLyrics,
            hasNames = nextHasNames,
            online = online,
            dataSaving = dataSaving,
            onDemand = false,
            showsLines = true,
        ) == SessionLyricsLoadDecision.Search
    } else {
        nextHasNames && online && !dataSaving
    }
}
