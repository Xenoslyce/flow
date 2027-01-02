package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.player.MusicRadioPlanner

/** One gather's picks with the generation they were mixed under, for the publish recheck (moved out of the session, Jan 2). */
internal data class GatheredPicks(
    val picks: List<RadioPick>,
    val generation: Long,
)

/** Adds [tracks] to a radio's no-repeat memory, by song, kept bounded with the oldest out first (moved out of the session, Jan 2). */
internal fun MutableSet<String>.remember(tracks: List<MusicTrack>) {
    if (tracks.isEmpty()) return
    synchronized(this) {
        tracks.forEach { addAll(MusicRadioPlanner.keysOf(it)) }
        val iterator = iterator()
        repeat(size - MusicRadioPlanner.MAX_STATION_HISTORY) {
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }
}

/**
 * Fork (Jan 2): what opens the radio of a song off YouTube (SoundCloud, Bandcamp, a file) that YouTube Music had nothing for:
 * the songs its own sources found, the slower ones waited for ([late]). Flow's station knows nothing of such a song and
 * followed whatever YouTube lists beside an obscure upload (nursery rhymes and New Year's songs for eddison's "bee sex"), so
 * it opens only when this is null: a song on YouTube, or sources that found nothing. A song on YouTube whose radio came
 * back [cold] ([ColdRadio]) opens the same way.
 */
internal suspend fun openingSources(
    seed: MusicTrack,
    gathered: GatheredPicks,
    cold: Boolean = false,
    late: suspend () -> GatheredPicks,
): GatheredPicks? {
    if (!cold && !MusicIds.isOffYouTube(seed.videoId)) return null
    return gathered.takeIf { it.picks.isNotEmpty() } ?: late().takeIf { it.picks.isNotEmpty() }
}
