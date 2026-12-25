/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/** Total verified resolution attempts one Play tap may make, primary included. */
const val MAX_VERIFIED_PLAYBACK_ATTEMPTS = 4

/** One Play tap's ordered verified requests: the selected source first, then fallbacks. */
data class VerifiedPlaybackPlan(
    val requests: List<VideoRecipePlaybackRequest>,
) {
    init {
        require(requests.isNotEmpty()) { "a playback plan needs a primary request" }
    }

    val primary: VideoRecipePlaybackRequest get() = requests.first()

    val fallbacks: List<VideoRecipePlaybackRequest> get() = requests.drop(1)
}

/**
 * Keeps automatic fallback on the primary Play action only: the resolved episode row when it is
 * the actionable primary, or the first verified candidate when no episode row owns the primary
 * action. A manual "Play from" request stands alone so an explicit source is never replaced.
 */
internal fun verifiedPlaybackRequestOrder(
    request: VideoRecipePlaybackRequest,
    playback: OnlinePlaybackAssessment?,
    hasRecipePlay: Boolean = true,
    hasVideoClick: Boolean = true,
): List<VideoRecipePlaybackRequest> {
    if (playback == null) return listOf(request)
    val resolved = playback.episodePlan?.playable
    val episodeActionable =
        when (resolved?.playbackKind) {
            EpisodePlaybackKind.HLS_MASTER -> playback.episodeRequest != null && hasRecipePlay
            EpisodePlaybackKind.YOUTUBE_WATCH -> resolved.videoId != null && hasVideoClick
            null -> false
        }
    val ordered =
        if (episodeActionable) {
            if (playback.episodeRequest == request) {
                listOf(request) + playback.candidates.map { it.request }
            } else {
                listOf(request)
            }
        } else {
            val first = playback.candidates.firstOrNull()?.request
            if (first != null && first == request) {
                playback.candidates.map { it.request }
            } else {
                listOf(request)
            }
        }
    return ordered.distinct().take(MAX_VERIFIED_PLAYBACK_ATTEMPTS)
}

internal fun OnlinePlaybackAssessment.ownsPlaybackRequest(request: VideoRecipePlaybackRequest): Boolean =
    episodeRequest == request || candidates.any { it.request == request }
