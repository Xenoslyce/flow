package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.model.Video

/**
 * Fork (Jan 2, Milestone 2 B2): the episode after [current] in [episodes], by season and number; null after the last one.
 * Specials (season 0) follow each other and never run on into the first season.
 */
internal fun nextEpisode(
    episodes: List<OnlineEpisode>,
    current: OnlineEpisodeRequest,
): OnlineEpisodeRequest? =
    episodes
        .filter { it.episode >= 1 && (it.season == 0) == (current.season == 0) }
        .map { OnlineEpisodeRequest(it.season, it.episode) }
        .distinct()
        .sortedWith(compareBy({ it.season }, { it.episode }))
        .firstOrNull { it.season > current.season || (it.season == current.season && it.episode > current.episode) }

/** The official YouTube upload a plan resolved, as the video player takes it; null for any other kind of playback. */
internal fun ResolvedEpisodePlayback.watchVideo(): Video? {
    if (playbackKind != EpisodePlaybackKind.YOUTUBE_WATCH) return null
    val id = videoId ?: return null
    return Video(
        id = id,
        title = title,
        channelName = attribution,
        channelId = attributionId,
        thumbnailUrl = "",
        duration = durationSeconds,
        viewCount = 0,
        uploadDate = "",
    )
}
