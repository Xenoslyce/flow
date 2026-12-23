/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.Player

/**
 * Small pure rules the live and recipe player share, kept apart from the ViewModel so each one has a
 * test of its own and the ViewModel stays a wiring layer.
 */
internal object LivePlaybackPolicy {
    /** A resume point closer than this to either end is not worth keeping. */
    const val RESUME_EDGE_MS = 5_000L

    /** How far the skip buttons move a recipe that is not live. */
    const val SKIP_MS = 10_000L

    /**
     * True when the player paused itself for a reason the viewer would call their own: headphones
     * unplugged, or another app took audio focus for good. Those pauses must stick like a tap on
     * pause, or the next return to the screen would restart sound from the phone's speaker.
     * Transient focus loss is a suppression, not a pause, so it never reaches this check.
     */
    fun systemPauseKeepsPaused(reason: Int): Boolean =
        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS

    /**
     * Where a failed recipe should pick up after Retry: the last position of a video that is not
     * live, unless it was still at the very start or already at the very end. Live streams always
     * rejoin at the live edge, so they never get one.
     */
    fun recipeResumePosition(
        isLive: Boolean,
        positionMs: Long,
        durationMs: Long,
    ): Long? {
        if (isLive || positionMs < RESUME_EDGE_MS) return null
        if (durationMs > 0L && positionMs > durationMs - RESUME_EDGE_MS) return null
        return positionMs
    }

    /**
     * The screen stays awake while the viewer wants the video to play and it can still play: not
     * after a pause, not on the error screen and not once a film has ended.
     */
    fun keepsScreenOn(
        playWhenReady: Boolean,
        playbackState: Int,
    ): Boolean = playWhenReady && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED

    /** A skip target inside the video: never before the start or past the known end. */
    fun skipTarget(
        positionMs: Long,
        deltaMs: Long,
        durationMs: Long,
    ): Long {
        val target = (positionMs + deltaMs).coerceAtLeast(0L)
        return if (durationMs > 0L) target.coerceAtMost(durationMs) else target
    }
}
