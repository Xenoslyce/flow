package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.MusicRadioPlanner

/** One gather's picks with the generation they were mixed under, for the publish recheck (moved out of the session, Jan 2). */
internal data class GatheredPicks(
    val picks: List<RadioPick>,
    val generation: Long,
)

/** Adds [tracks] to a radio's no-repeat memory [served], by song, kept bounded with the oldest out first (moved out of the session, Jan 2). */
internal fun rememberServed(
    served: MutableSet<String>,
    tracks: List<MusicTrack>,
) {
    if (tracks.isEmpty()) return
    synchronized(served) {
        tracks.forEach { served.addAll(MusicRadioPlanner.keysOf(it)) }
        val iterator = served.iterator()
        repeat(served.size - MusicRadioPlanner.MAX_STATION_HISTORY) {
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }
}
