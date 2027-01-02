package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.MusicRadioPlanner

/**
 * Fork (Jan 2), owner: "Queues should also save the in state endless radio results, seems to only be saving what comes before
 * the endless radio and DJ switches." A saved queue keeps the radio's up-next songs beside its own; switching back to it leaves
 * them here for the song it picks up at ([leave]), and the radio takes them as its pool when that queue starts ([adopt]),
 * playing on from them instead of starting a new radio over them.
 */
internal object KeptRadioPool {
    /** How long kept songs wait for their queue to start; a switch that never started leaves nothing behind. */
    const val WAIT_MS = 30_000L

    private class Kept(
        val songId: String,
        val pool: List<MusicTrack>,
        val radio: Boolean,
        val atMs: Long,
    )

    @Volatile private var kept: Kept? = null

    /** The radio's songs [pool] of a saved queue that picks up at [songId]; [radio] when a Start radio ran on it. */
    fun leave(
        songId: String,
        pool: List<MusicTrack>,
        radio: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        kept = if (pool.isEmpty() || songId.isBlank()) null else Kept(songId, pool, radio, nowMs)
    }

    /** The songs left for a queue starting at [songId] (or at [playingId], the upload playing it), taken once; null for none. */
    fun take(
        songId: String,
        playingId: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<List<MusicTrack>, Boolean>? {
        val left = kept ?: return null
        if (nowMs - left.atMs > WAIT_MS) return null.also { kept = null }
        if (left.songId != songId && left.songId != playingId) return null
        kept = null
        return left.pool to left.radio
    }

    /** Puts the songs left for [songId]'s queue in the radio's pool, remembered as [served]; false when none were left for it. */
    fun adopt(
        songId: String,
        served: MutableSet<String>,
    ): Boolean {
        val manager = EnhancedMusicPlayerManager
        val (pool, radio) = take(songId, manager.currentTrack.value?.videoId) ?: return false
        manager.updateAutomixItems(pool, MusicRadioPlanner.NO_ARTIST_CAP)
        if (radio) manager.setRadioStationActive(true)
        served.remember(manager.automixItems.value)
        return manager.automixItems.value.isNotEmpty()
    }
}
