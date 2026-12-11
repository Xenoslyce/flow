package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.RelatedMusic

internal fun song(
    id: String,
    artist: String,
    title: String = "Song $id",
    channelId: String = "",
    album: String = "",
    albumId: String? = null,
): MusicTrack =
    MusicTrack(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = "",
        duration = 200,
        album = album,
        albumId = albumId,
        channelId = channelId,
        artists = listOf(MusicArtist(name = artist, id = channelId.ifBlank { null })),
    )

internal fun stationTrack(
    id: String,
    artist: String,
): StationTrack = StationTrack(videoId = id, title = "Song $id", artist = artist)

internal fun localFile(
    id: Long,
    artist: String,
    title: String = "Local $id",
    album: String = "",
    genre: String = "",
): LocalMediaItem =
    LocalMediaItem(
        id = id,
        isVideo = false,
        contentUri = "content://media/$id",
        title = title,
        durationMs = 200_000,
        sizeBytes = 1,
        dateAddedMs = 0,
        artist = artist,
        album = album,
        genre = genre,
    )

internal fun related(vararg tracks: MusicTrack): RelatedMusic =
    RelatedMusic(
        seed = null,
        seedArtistId = null,
        tracks = tracks.toList(),
        radioTracks = emptyList(),
        otherPerformances = emptyList(),
        similarArtists = emptyList(),
        playlists = emptyList(),
        artistAlbums = emptyList(),
    )

internal fun channel(
    channelId: String,
    name: String,
    topTracks: List<MusicTrack> = emptyList(),
): ArtistDetails = ArtistDetails(name = name, channelId = channelId, thumbnailUrl = "", subscriberCount = 0, topTracks = topTracks)

/** Station sources served from memory; a missing entry reads as a failed or empty fetch. */
internal class FakeStationSources(
    var local: List<LocalMediaItem> = emptyList(),
    var likedTracks: List<MusicTrack> = emptyList(),
    var historyTracks: List<MusicTrack> = emptyList(),
    var graph: Map<String, RelatedMusic> = emptyMap(),
    var channels: Map<String, ArtistDetails> = emptyMap(),
    var albums: Map<String, List<MusicTrack>> = emptyMap(),
    var searches: Map<String, List<MusicTrack>> = emptyMap(),
    var isOnline: Boolean = true,
    var twins: Map<String, String> = emptyMap(),
) : StationSources {
    val relatedCalls = mutableListOf<String>()

    override suspend fun localMusic(): List<LocalMediaItem> = local

    override suspend fun liked(): List<MusicTrack> = likedTracks

    override suspend fun history(): List<MusicTrack> = historyTracks

    override suspend fun related(videoId: String): RelatedMusic? {
        relatedCalls += videoId
        return graph[videoId]
    }

    override suspend fun artist(channelId: String): ArtistDetails? = channels[channelId]

    override suspend fun albumTracks(albumId: String): List<MusicTrack> = albums[albumId].orEmpty()

    override suspend fun search(query: String): List<MusicTrack> = if (isOnline) searches[query].orEmpty() else emptyList()

    override fun online(): Boolean = isOnline

    override suspend fun youTubeTwin(seed: StationSeed): String? = twins[seed.id]
}
