package io.github.aedev.flow.data.scrobble.override

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedChannel
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offers to scrobble a video that looks like music but was never marked.
 *
 * [VideoMusicScrobbles] only scrobbles marked videos, so confirming here simply writes the marks —
 * the existing video-player scrobble path then handles now-playing and the listen threshold. The
 * prompt is shown at most once per video per process; dismissing it never writes a mark.
 */
@Singleton
class MusicDetectionPrompter
    @Inject
    constructor(
        private val overrides: MusicOverrideStore,
    ) {
        private val _pending = MutableStateFlow<Video?>(null)
        val pending: StateFlow<Video?> = _pending.asStateFlow()

        private val asked = HashSet<String>()

        /**
         * Called when a video starts in video mode, and again as the watch page fills in its
         * category, description and channel badge. Shows a prompt when the video looks like a
         * song, is neither marked nor already asked, and is not a Short or live stream.
         */
        fun consider(
            video: Video,
            artistChannel: Boolean = false,
        ) {
            // A different video starting replaces any prompt still open for the previous one.
            if (_pending.value?.id != video.id) _pending.value = null
            if (video.isShort || video.isLive || video.id.isBlank()) return
            if (video.id in asked) return
            if (overrides.overrides.value.marks(video.id, video.channelId)) return
            if (!MusicHeuristics.looksLikeMusicVideo(video, artistChannel)) return
            asked += video.id
            _pending.value = video
        }

        /** Viewer accepted: mark the video and its channel so the normal scrobble path takes over. */
        suspend fun accept() {
            val video = _pending.value ?: return
            _pending.value = null
            overrides.setVideo(MarkedVideo(id = video.id, title = video.title, channel = video.channelName), true)
            if (video.channelId.isNotBlank()) {
                overrides.setChannel(MarkedChannel(id = video.channelId, name = video.channelName), true)
            }
        }

        /** Viewer declined: clear the prompt without writing anything. */
        fun dismiss() {
            _pending.value = null
        }

        /** Called when the player is cleared so a stale prompt cannot linger over another video. */
        fun clear() {
            _pending.value = null
        }
    }
