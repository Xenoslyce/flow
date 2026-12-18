package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.musicArtistKey

fun canonicalTrackKey(
    artistKey: String,
    title: String,
    artistName: String = artistKey,
): String = "${artistKey.lowercase()}|${SongIdentity.titleKey(title, artistName)}"

fun MusicTrack.canonicalKey(): String {
    val primary = artists.firstOrNull()
    val displayName = primary?.name ?: artist
    val artistKey = musicArtistKey(primary?.id ?: channelId.takeIf { it.isNotBlank() }, displayName)
    // Duration stays out of the key: its only consumers compare keys for equality
    // (played-suppression and distinctBy in deep-cuts), so a duration bucket can
    // only split one recording at a boundary (199s vs 200s) without ever being
    // able to express a tolerance window, and SongIdentity identity is
    // duration-free everywhere else this song is recognised.
    return canonicalTrackKey(artistKey, title, displayName)
}
