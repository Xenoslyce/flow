package io.github.aedev.flow.ui.screens.music.collection

import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.model.toMusicTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.record.isKnownArtist
import io.github.aedev.flow.data.music.record.isKnownTitle

/**
 * Liked songs in the order they were liked. A song also kept in the music favorites comes with the
 * album, artists and length saved there; any other is built from what its like recorded. A song
 * that is downloaded takes what its like lacks from its download row, the details record, so a
 * row that has one never waits on the network (OMEGA 9.4).
 */
internal fun likedMusicTracks(
    liked: List<LikedVideoInfo>,
    favorites: List<MusicTrack>,
    downloaded: Map<String, MusicTrack> = emptyMap(),
): List<MusicTrack> {
    val saved = favorites.associateBy { it.videoId }
    return liked.map { like ->
        val track = saved[like.videoId]?.takeIf { isKnownTitle(it.title, it.videoId) } ?: like.toMusicTrack()
        downloaded[like.videoId]?.let(track::filledFrom) ?: track
    }
}

/** This song with each fact it lacks taken from [record], never replacing one it has. */
internal fun MusicTrack.filledFrom(record: MusicTrack): MusicTrack {
    val title = title.takeIf { isKnownTitle(it, videoId) } ?: record.title.takeIf { isKnownTitle(it, videoId) }
    val artist = artist.takeIf(::isKnownArtist) ?: record.artist.takeIf(::isKnownArtist)
    val duration = duration.takeIf { it > 0 } ?: record.duration.takeIf { it > 0 }
    if (title == null && artist == null && duration == null) return this
    return copy(
        title = title ?: this.title,
        artist = artist ?: this.artist,
        duration = duration ?: this.duration,
        album = album.ifBlank { record.album },
    )
}
