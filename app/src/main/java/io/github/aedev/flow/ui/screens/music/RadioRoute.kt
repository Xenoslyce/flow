package io.github.aedev.flow.ui.screens.music

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds

/** Where a one-tap radio request for a song must go. */
internal enum class RadioRoute {
    /** YouTube Music's own radio, seeded by the song's video id. */
    PLAIN_YOUTUBE,

    /** The on-device station, seeded from the song's metadata: a device file or web song has no YouTube radio to seed. */
    STATION,
}

/** A device file or a SoundCloud or Bandcamp song routes to the station; a YouTube song keeps its plain radio. */
internal fun radioRouteFor(track: MusicTrack): RadioRoute =
    if (MusicIds.isOffYouTube(track.videoId)) RadioRoute.STATION else RadioRoute.PLAIN_YOUTUBE

/**
 * Fork (Milestone 2, A1): where a one-tap Start radio goes by default. Every song with an id starts
 * Flow's own station; YouTube Music's mix stays one tap away on the Start radio dial. [radioRouteFor]
 * still says which songs have no YouTube radio to fall back to.
 */
internal fun defaultRadioRouteFor(track: MusicTrack): RadioRoute =
    if (track.videoId.isBlank()) RadioRoute.PLAIN_YOUTUBE else RadioRoute.STATION

/** Whether [track] has a YouTube Music mix to fall back to when its station can't start. */
internal fun hasYouTubeMix(track: MusicTrack): Boolean = radioRouteFor(track) == RadioRoute.PLAIN_YOUTUBE
