package io.github.aedev.flow.player.radio

import androidx.media3.common.C
import androidx.media3.common.Player

/**
 * Fork (Dec 28): when endless radio starts. Start radio follows the song the listener picked, at once. A queue of several songs used to
 * get its radio when it began, from the song it began with, so after an album or a shuffled playlist the radio followed a song heard
 * half an hour before. It now waits until the queue nears its end and starts from the song then playing. A playlist's own mix still
 * starts at once.
 */
internal object QueueTail {
    /** Whether a new queue of [queueSize] songs waits to start its radio: more songs than [upcoming] after the first, and no playlist mix. */
    fun waits(
        queueSize: Int,
        playlistId: String?,
        upcoming: Int,
    ): Boolean = playlistId == null && queueSize > upcoming + 1

    /** Whether the radio a queue waited on starts now: the queue ended, or [upcoming] songs or fewer are left in play order. */
    fun due(
        player: Player,
        ended: Boolean,
        upcoming: Int,
    ): Boolean = ended || songsLeft(player, upcoming + 1) <= upcoming

    /** The songs the player will still play after this one, in its own order (shuffle included), counted up to [cap]. */
    private fun songsLeft(
        player: Player,
        cap: Int,
    ): Int {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return 0
        var index = player.currentMediaItemIndex
        var left = 0
        while (left < cap) {
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (index == C.INDEX_UNSET) break
            left++
        }
        return left
    }
}
