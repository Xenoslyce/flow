package io.github.aedev.flow.data.podcasts.youtube

import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.podcasts.PodcastEpisode
import io.github.aedev.flow.data.podcasts.PodcastFeed

/** Reads YouTube playlists, albums and channels into the existing podcast feed/episode models. */
internal object YouTubePodcastSource {
    private const val MAX_EPISODES = 100
    private const val MAX_PAGES = 10
    private const val UPLOADS_PREFIX = "UU"
    private const val CHANNEL_PREFIX = "UC"
    private val VIDEO_ID = Regex("""[A-Za-z0-9_-]{11}""")

    suspend fun load(ref: YouTubePodcastRef): PodcastFeed? =
        when (ref.kind) {
            YouTubePodcastRef.Kind.PLAYLIST, YouTubePodcastRef.Kind.ALBUM -> loadPlaylist(ref.id)
            YouTubePodcastRef.Kind.CHANNEL -> loadChannel(ref.id)
        }

    private suspend fun loadChannel(channelId: String): PodcastFeed? {
        val uploadsId = UPLOADS_PREFIX + channelId.removePrefix(CHANNEL_PREFIX)
        return loadPlaylist(uploadsId) ?: loadArtist(channelId)
    }

    private suspend fun loadPlaylist(playlistId: String): PodcastFeed? {
        val details = YouTubeMusicService.fetchPlaylistDetails(playlistId) ?: return null
        val episodes = mutableListOf<PodcastEpisode>()
        val seen = HashSet<String>()
        details.tracks.forEach { append(it, episodes, seen) }

        var continuation = details.continuation?.takeIf(String::isNotBlank)
        var pages = 0
        while (continuation != null && pages < MAX_PAGES && episodes.size < MAX_EPISODES) {
            val (tracks, next) = YouTubeMusicService.fetchPlaylistContinuation(details.id, continuation)
            if (tracks.isEmpty()) break
            tracks.forEach { append(it, episodes, seen) }
            continuation = next?.takeIf(String::isNotBlank)
            pages++
        }

        return episodes.takeIf(List<PodcastEpisode>::isNotEmpty)?.let {
            PodcastFeed(
                title = details.title,
                description = details.author,
                artworkUrl = details.thumbnailUrl.takeIf(String::isNotBlank),
                episodes = it,
            )
        }
    }

    private suspend fun loadArtist(channelId: String): PodcastFeed? {
        val artist = YouTubeMusicService.fetchArtistDetails(channelId) ?: return null
        val episodes = mutableListOf<PodcastEpisode>()
        val seen = HashSet<String>()
        (artist.topTracks + artist.videos).forEach { append(it, episodes, seen) }
        return episodes.takeIf(List<PodcastEpisode>::isNotEmpty)?.let {
            PodcastFeed(
                title = artist.name,
                description = artist.description,
                artworkUrl = artist.thumbnailUrl.takeIf(String::isNotBlank),
                episodes = it,
            )
        }
    }

    private fun append(
        track: MusicTrack,
        episodes: MutableList<PodcastEpisode>,
        seen: MutableSet<String>,
    ) {
        val videoId = track.videoId.takeIf(VIDEO_ID::matches) ?: return
        if (!seen.add(videoId) || episodes.size >= MAX_EPISODES) return
        episodes +=
            PodcastEpisode(
                id = videoId,
                title = track.title.takeIf(String::isNotBlank) ?: videoId,
                // MusicNavigation maps episode.id to MusicTrack.videoId, which is what the player
                // resolves into a playable YouTube stream; audioUrl stays empty without a direct one.
                audioUrl = "",
                description = track.artist,
                artworkUrl = track.thumbnailUrl.takeIf(String::isNotBlank),
                durationMs = track.duration.toLong().coerceAtLeast(0L) * 1_000L,
            )
    }
}
