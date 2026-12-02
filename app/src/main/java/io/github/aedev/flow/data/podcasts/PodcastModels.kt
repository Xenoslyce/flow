package io.github.aedev.flow.data.podcasts

import kotlinx.serialization.Serializable

/** A parsed podcast feed: show metadata plus its episodes, newest first. */
@Serializable
data class PodcastFeed(
    val title: String = "",
    val description: String = "",
    val artworkUrl: String? = null,
    val websiteUrl: String? = null,
    val episodes: List<PodcastEpisode> = emptyList(),
) {
    companion object {
        val EMPTY = PodcastFeed()
    }
}

/** One downloadable episode. [id] is the feed's guid, falling back to its enclosure url. */
@Serializable
data class PodcastEpisode(
    val id: String,
    val title: String,
    val audioUrl: String,
    val description: String = "",
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
    val publishedAtMillis: Long = 0L,
)

/** A followed feed. [feedUrl] is the stable key, even when the show renames itself. */
@Serializable
data class PodcastSubscription(
    val feedUrl: String,
    val title: String = "",
    val description: String = "",
    val artworkUrl: String? = null,
    val addedAtMillis: Long = 0L,
)

/** Where playback stopped for one episode; [durationMs] is what the feed reported at the time. */
@Serializable
data class PlaybackPosition(
    val episodeId: String,
    val positionMs: Long,
    val durationMs: Long = 0L,
    val updatedAtMillis: Long = 0L,
)
