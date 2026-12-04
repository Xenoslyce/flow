package io.github.aedev.flow.ui.screens.podcasts

import io.github.aedev.flow.data.podcasts.PlaybackPosition
import io.github.aedev.flow.data.podcasts.PodcastEpisode
import io.github.aedev.flow.data.podcasts.PodcastFeed
import io.github.aedev.flow.data.podcasts.PodcastResumePolicy
import io.github.aedev.flow.data.podcasts.PodcastSubscription
import io.github.aedev.flow.utils.formatDurationMillis

enum class PodcastSource {
    RSS,
    YOUTUBE,
}

internal data class PodcastViewState(
    val source: PodcastSource = PodcastSource.RSS,
    val selectedFeedUrl: String? = null,
    val feed: PodcastFeed = PodcastFeed.EMPTY,
    val loadingFeed: Boolean = false,
    val feedFailed: Boolean = false,
    val subscribing: Boolean = false,
    val subscribeFailed: Boolean = false,
)

data class PodcastsUiState(
    val source: PodcastSource = PodcastSource.RSS,
    val subscriptions: List<PodcastSubscription> = emptyList(),
    val positions: Map<String, PlaybackPosition> = emptyMap(),
    val selectedFeedUrl: String? = null,
    val episodes: List<PodcastEpisode> = emptyList(),
    val loadingFeed: Boolean = false,
    val feedFailed: Boolean = false,
    val subscribing: Boolean = false,
    val subscribeFailed: Boolean = false,
    val currentEpisodeId: String? = null,
    val isPlaying: Boolean = false,
)

internal fun PodcastsUiState.startPosition(episode: PodcastEpisode): Long =
    PodcastResumePolicy.startPosition(positions[episode.id], episode)

internal fun PodcastEpisode.durationLabel(): String? = durationMs.takeIf { it > 0L }?.let(::formatDurationMillis)
