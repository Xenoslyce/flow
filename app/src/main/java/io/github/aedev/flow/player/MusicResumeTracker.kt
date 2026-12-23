package io.github.aedev.flow.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.podcasts.PodcastStore
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saves where podcasts and other long tracks stop, on the player's own events: a pause, leaving the
 * track, and the service going away. No timer runs, and nothing is written while the setting is off.
 * A video played from a video list in the car (#1657) is saved to the watch history whatever its length,
 * as the video player would save it. A podcast episode keeps its place in the podcast store, whatever
 * its length or the setting, so it resumes from the podcast list even after that screen is gone.
 */
@Singleton
class MusicResumeTracker
    @Inject
    constructor(
        private val viewHistory: ViewHistory,
        private val preferences: PlayerPreferences,
        private val podcasts: PodcastStore,
    ) {
        // Outlives the service, so the save from onDestroy still lands.
        private val writes = SupervisorJob()
        private val scope = CoroutineScope(writes + PerformanceDispatcher.diskIO)

        /** A podcast episode, not a song: the listen is not music taste or a scrobble. */
        fun isPodcastEpisode(mediaId: String?): Boolean = mediaId != null && podcasts.isEpisode(mediaId)

        /** Waits for saves still being written, before a profile switch restarts the process. */
        suspend fun awaitWrites() = writes.children.toList().joinAll()

        fun attach(player: Player) {
            player.addListener(
                object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!isPlaying) saveCurrent(player)
                    }

                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int,
                    ) {
                        val left = oldPosition.mediaItem ?: return
                        if (left.mediaId == newPosition.mediaItem?.mediaId) return
                        // Fork: an item with no length in its metadata takes the one the player measured.
                        val durationMs = left.mediaMetadata.durationMs ?: player.windowDurationMs(oldPosition.mediaItemIndex) ?: return
                        val finished = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                        save(left, if (finished) durationMs else oldPosition.positionMs, durationMs)
                    }
                },
            )
        }

        fun saveCurrent(player: Player) {
            val item = player.currentMediaItem ?: return
            val durationMs = item.mediaMetadata.durationMs ?: player.duration.takeIf { it != C.TIME_UNSET } ?: return
            save(item, player.currentPosition, durationMs)
        }

        private fun save(
            item: MediaItem,
            positionMs: Long,
            durationMs: Long,
        ) {
            val metadata = item.mediaMetadata
            if (item.isVideoListItem) {
                scope.launch {
                    viewHistory.savePlaybackPosition(
                        videoId = item.mediaId,
                        position = positionMs.coerceIn(0L, durationMs),
                        duration = durationMs,
                        title = metadata.title?.toString().orEmpty(),
                        thumbnailUrl = metadata.webArtworkUrl.orEmpty(),
                        channelName = metadata.artist?.toString().orEmpty(),
                    )
                }
                return
            }
            if (podcasts.isEpisode(item.mediaId)) {
                scope.launch { podcasts.keepPlace(item.mediaId, positionMs.coerceIn(0L, durationMs), durationMs) }
                return
            }
            if (!MusicResumePolicy.isLongTrack(durationMs)) return
            scope.launch {
                if (!preferences.musicResumeLongTracks.first()) return@launch
                viewHistory.saveMusicPosition(
                    videoId = item.mediaId,
                    position = positionMs.coerceIn(0L, durationMs),
                    duration = durationMs,
                    title = metadata.title?.toString().orEmpty(),
                    thumbnailUrl = metadata.webArtworkUrl.orEmpty(),
                    channelName = metadata.artist?.toString().orEmpty(),
                )
            }
        }
    }

/** The length the player measured for the item at [index], or null while it is unknown. */
private fun Player.windowDurationMs(index: Int): Long? {
    val timeline = currentTimeline
    if (index !in 0 until timeline.windowCount) return null
    return timeline
        .getWindow(
            index,
            androidx.media3.common.Timeline
                .Window(),
        ).durationMs
        .takeIf { it != C.TIME_UNSET }
}
