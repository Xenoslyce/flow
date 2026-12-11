package io.github.aedev.flow.data.podcasts

import io.github.aedev.flow.player.PlaybackResumePolicy

/** Pure resume decisions for podcast episodes, sharing the app's playback thresholds. */
object PodcastResumePolicy {
    /** Where [episode] should start given its saved position, or zero when it should restart. */
    fun startPosition(
        saved: PlaybackPosition?,
        episode: PodcastEpisode,
    ): Long =
        PlaybackResumePolicy.resolveStartPosition(
            savedPosition = saved?.positionMs ?: 0L,
            durationMs = episode.durationMs,
            resumeAllowed = true,
        )

    /**
     * The position to persist after playback stops, or null when none should be kept. The caller
     * injects [nowMillis] so this stays pure and unit-testable without a clock.
     */
    fun capture(
        episodeId: String,
        durationMs: Long,
        positionMs: Long,
        nowMillis: Long,
    ): PlaybackPosition? {
        if (positionMs <= 0L) return null
        val kept = if (durationMs > 0L) positionMs.coerceAtMost(durationMs) else positionMs
        if (durationMs > 0L && PlaybackResumePolicy.shouldRestartCompletedPlayback(kept, durationMs)) return null
        return PlaybackPosition(
            episodeId = episodeId,
            positionMs = kept,
            durationMs = durationMs,
            updatedAtMillis = nowMillis,
        )
    }
}
