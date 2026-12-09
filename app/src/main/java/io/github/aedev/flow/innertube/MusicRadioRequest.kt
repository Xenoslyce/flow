package io.github.aedev.flow.innertube

import io.github.aedev.flow.innertube.models.WatchEndpoint

/**
 * The watch-next shape YouTube Music uses for a seeded radio.
 *
 * `RDAMVM` is only the queue id; `params = wAEB` is the start-radio switch ytmusicapi sends
 * (`radio=True`). `AUTOMIX_SETTING_NORMAL` and the persistent-panel/audio-only flags are the
 * rest of the music queue request, without which the response is a plain watch queue instead
 * of an automix. The radio page changes between requests, which is what keeps a refill fresh.
 */
object MusicRadioRequest {
    const val START_RADIO_PARAMS = "wAEB"
    const val TUNER_NORMAL = "AUTOMIX_SETTING_NORMAL"

    fun song(seedId: String): WatchEndpoint =
        WatchEndpoint(
            videoId = seedId,
            playlistId = "RDAMVM$seedId",
            params = START_RADIO_PARAMS,
        )

    /**
     * Playlist radio is `RDAMPL` + the bare playlist id. Mixes (`RDCLAK…`) and artist radio
     * (`RDEM…`) already carry their own radio id and must not be prefixed again.
     */
    fun playlist(playlistId: String): WatchEndpoint {
        val bare = playlistId.removePrefix("VL")
        val id =
            if (bare.startsWith("RD")) {
                bare
            } else {
                "RDAMPL$bare"
            }
        return WatchEndpoint(playlistId = id, params = START_RADIO_PARAMS)
    }
}
