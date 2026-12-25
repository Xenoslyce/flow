package io.github.aedev.flow.player.radio

import android.util.Log
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.station.StationDepth
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.data.recommendation.music.station.StationSeed
import io.github.aedev.flow.data.recommendation.music.station.StationStart
import io.github.aedev.flow.data.recommendation.music.station.runSuspendCatching

/**
 * Fork (Milestone 2, A1): starts Flow's own station from [seed] for a new queue's autoplay and
 * returns its opening songs, the seed left out because it is already playing. Null when the station
 * can't start (too few songs, an error), so the radio falls back to YouTube Music's mix.
 */
internal suspend fun StationEngine.ownRadio(seed: MusicTrack): List<MusicTrack>? {
    val started =
        runSuspendCatching { start(listOf(StationSeed.track(seed)), StationDepth.DEFAULT, seed) }
            .onFailure { Log.w("MusicRadioSession", "Own station didn't start: ${it.message}") }
            .getOrNull()
    return (started as? StationStart.Started)?.queue?.drop(1)?.takeIf { it.isNotEmpty() }
}
