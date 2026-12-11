package io.github.aedev.flow.data.music.sources

import io.github.aedev.flow.data.localmedia.LocalMediaIds

/** What kind of song an id names, for code that only works with YouTube's. */
object MusicIds {
    /** A device file or a SoundCloud or Bandcamp song: no YouTube lookup, sync write or engine signal applies. */
    fun isOffYouTube(id: String?): Boolean = LocalMediaIds.isLocal(id) || ExternalMusicIds.isExternal(id)
}
