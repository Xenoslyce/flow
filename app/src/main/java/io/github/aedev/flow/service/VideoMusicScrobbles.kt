package io.github.aedev.flow.service

import android.os.SystemClock
import androidx.annotation.MainThread
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.music.model.toMusicTrack
import io.github.aedev.flow.data.scrobble.ScrobbleRules
import io.github.aedev.flow.data.scrobble.Scrobbler
import io.github.aedev.flow.data.scrobble.override.MusicOverrideStore
import io.github.aedev.flow.data.scrobble.override.MusicOverrides
import io.github.aedev.flow.data.scrobble.override.VideoAsSong
import io.github.aedev.flow.data.scrobble.override.VideoListenTracker
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.state.EnhancedPlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Scrobbles what the video player plays when the viewer marked the video or its channel as music.
 * Videos are otherwise never scrobbled, so an unmarked video reaches the scrobbler exactly as
 * before: not at all. Shorts and live streams are left out, since neither is a listen of a song.
 */
@Singleton
class VideoMusicScrobbles
    @Inject
    constructor(
        private val scrobbler: Scrobbler,
        private val overrides: MusicOverrideStore,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val tracker = VideoListenTracker(SystemClock::elapsedRealtime)
        private var attached = false
        private var scrobbleCheck: Job? = null

        private data class Playback(
            val videoId: String?,
            val isPlaying: Boolean,
            val isPrepared: Boolean,
            val hasEnded: Boolean,
            val isLive: Boolean,
        )

        /**
         * Follows the video player for the rest of the process; later calls do nothing. Runs on the
         * main thread because [playerDurationMs] reads the player.
         */
        @MainThread
        fun attach(
            playerState: StateFlow<EnhancedPlayerState>,
            currentVideo: StateFlow<Video?>,
            playerDurationMs: () -> Long?,
        ) {
            if (attached) return
            attached = true
            val playback =
                playerState
                    .map { Playback(it.currentVideoId, it.isPlaying, it.isPrepared, it.hasEnded, it.isLive) }
                    .distinctUntilChanged()
            scope.launch(Dispatchers.Main.immediate) {
                combine(playback, currentVideo, overrides.overrides) { s, v, m -> Triple(s, v, m) }.collect { (state, video, marks) ->
                    onChange(state, video, marks, playerDurationMs)
                }
            }
        }

        private fun onChange(
            state: Playback,
            video: Video?,
            marks: MusicOverrides,
            playerDurationMs: () -> Long?,
        ) {
            scrobbleCheck?.cancel()
            // An ended video closes its listen, so replaying it counts again.
            tracker.onItem(state.videoId?.takeUnless { it.isBlank() || state.hasEnded }, System.currentTimeMillis())
            tracker.onPlaying(state.isPlaying)

            val playing = video?.takeIf { it.id == tracker.itemId } ?: return
            if (state.isLive || playing.isLive || playing.isShort) return
            if (!marks.marks(playing.id, playing.channelId)) return
            val durationMs =
                playing.duration
                    .toLong()
                    .takeIf { it > 0 }
                    ?.times(1000)
                    ?: playerDurationMs()?.takeIf { it > 0 }
                    ?: return
            val thresholdMs = ScrobbleRules.thresholdMs(durationMs) ?: return
            val song = VideoAsSong.song(playing.toMusicTrack())

            if (state.isPlaying && tracker.markAnnounced()) scrobbler.onNowPlaying(song, durationMs)
            val remainingMs = tracker.remainingMs(thresholdMs) ?: return
            scrobbleCheck =
                scope.launch(Dispatchers.Main.immediate) {
                    delay(remainingMs)
                    if (tracker.itemId == playing.id && tracker.markScrobbled()) {
                        scrobbler.onListened(song, durationMs, thresholdMs, tracker.startedAtMs)
                    }
                }
        }
    }
