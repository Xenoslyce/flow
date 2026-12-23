/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LivePlaybackPolicyTest {
    @Test
    fun `unplugged headphones and lost focus keep the pause`() {
        assertThat(LivePlaybackPolicy.systemPauseKeepsPaused(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)).isTrue()
        assertThat(LivePlaybackPolicy.systemPauseKeepsPaused(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)).isTrue()
    }

    @Test
    fun `taps, end of media and remote changes are not system pauses`() {
        assertThat(LivePlaybackPolicy.systemPauseKeepsPaused(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)).isFalse()
        assertThat(LivePlaybackPolicy.systemPauseKeepsPaused(Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)).isFalse()
        assertThat(LivePlaybackPolicy.systemPauseKeepsPaused(Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)).isFalse()
        assertThat(LivePlaybackPolicy.systemPauseKeepsPaused(Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG)).isFalse()
    }

    @Test
    fun `a film resumes where it failed`() {
        assertThat(LivePlaybackPolicy.recipeResumePosition(isLive = false, positionMs = 3_600_000L, durationMs = 5_400_000L))
            .isEqualTo(3_600_000L)
    }

    @Test
    fun `a film with an unknown length still resumes`() {
        assertThat(LivePlaybackPolicy.recipeResumePosition(isLive = false, positionMs = 60_000L, durationMs = -1L))
            .isEqualTo(60_000L)
    }

    @Test
    fun `live, the first seconds and the last seconds start over`() {
        assertThat(LivePlaybackPolicy.recipeResumePosition(isLive = true, positionMs = 3_600_000L, durationMs = 0L)).isNull()
        assertThat(LivePlaybackPolicy.recipeResumePosition(isLive = false, positionMs = 4_999L, durationMs = 5_400_000L)).isNull()
        assertThat(LivePlaybackPolicy.recipeResumePosition(isLive = false, positionMs = 5_396_000L, durationMs = 5_400_000L)).isNull()
    }

    @Test
    fun `screen stays on only while the video is meant to play`() {
        assertThat(LivePlaybackPolicy.keepsScreenOn(playWhenReady = true, playbackState = Player.STATE_READY)).isTrue()
        assertThat(LivePlaybackPolicy.keepsScreenOn(playWhenReady = true, playbackState = Player.STATE_BUFFERING)).isTrue()
        assertThat(LivePlaybackPolicy.keepsScreenOn(playWhenReady = false, playbackState = Player.STATE_READY)).isFalse()
        assertThat(LivePlaybackPolicy.keepsScreenOn(playWhenReady = true, playbackState = Player.STATE_ENDED)).isFalse()
        assertThat(LivePlaybackPolicy.keepsScreenOn(playWhenReady = true, playbackState = Player.STATE_IDLE)).isFalse()
    }

    @Test
    fun `skips stay inside the video`() {
        assertThat(LivePlaybackPolicy.skipTarget(positionMs = 4_000L, deltaMs = -10_000L, durationMs = 60_000L)).isEqualTo(0L)
        assertThat(LivePlaybackPolicy.skipTarget(positionMs = 55_000L, deltaMs = 10_000L, durationMs = 60_000L)).isEqualTo(60_000L)
        assertThat(LivePlaybackPolicy.skipTarget(positionMs = 20_000L, deltaMs = 10_000L, durationMs = 60_000L)).isEqualTo(30_000L)
        assertThat(LivePlaybackPolicy.skipTarget(positionMs = 20_000L, deltaMs = 10_000L, durationMs = -1L)).isEqualTo(30_000L)
    }
}
