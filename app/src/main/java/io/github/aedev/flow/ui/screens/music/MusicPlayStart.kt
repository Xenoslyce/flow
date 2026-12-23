package io.github.aedev.flow.ui.screens.music

import android.net.Uri
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.podcasts.PodcastAudio
import io.github.aedev.flow.player.MusicResumePolicy
import io.github.aedev.flow.player.MusicSkipPolicy
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** What a tapped play reads from storage before it starts, and the history row it leaves behind. */
internal class MusicPlayStart(
    private val downloadManager: DownloadManager,
    private val viewHistory: ViewHistory,
    private val playerPreferences: PlayerPreferences,
    private val playlistRepository: PlaylistRepository,
) {
    companion object {
        private const val DOWNLOAD_LOOKUPS_AT_ONCE = 8

        /** Podcast episodes from a feed carry their audio file's own address, which plays as is. */
        fun directAudioUris(queue: List<MusicTrack>): Map<String, Uri> =
            queue
                .filter(PodcastAudio::isFeedEpisode)
                .associate { it.videoId to Uri.parse(it.sourceUrl.trim()) }
    }

    /** Offline copies of [queue], so they play from the device instead of the network. */
    suspend fun downloadedUris(queue: List<MusicTrack>): Map<String, Uri> =
        withContext(PerformanceDispatcher.diskIO) {
            // Fork: a few lookups at once (a record read and a file check each), so a tap in a list of a
            // thousand songs starts in a fraction of the time one-by-one took; the order is kept.
            val lookups = Semaphore(DOWNLOAD_LOOKUPS_AT_ONCE)
            queue
                .map { track ->
                    async {
                        lookups.withPermit {
                            val path = downloadManager.getDownloadedTrackPath(track.videoId) ?: return@withPermit null
                            val uri = if (path.startsWith("content://")) Uri.parse(path) else Uri.fromFile(File(path))
                            track.videoId to uri
                        }
                    }
                }.awaitAll()
                .filterNotNull()
                .toMap()
        }

    /** Where [track] should start: its saved place when it is long and resuming is on, else 0. */
    suspend fun resumePosition(track: MusicTrack): Long {
        if (!playerPreferences.musicResumeLongTracks.first()) return 0L
        return withContext(PerformanceDispatcher.diskIO) {
            val durationMs = track.duration * 1000L
            MusicResumePolicy.startPosition(
                savedPosition = viewHistory.getSavedPosition(track.videoId),
                durationMs = durationMs.takeIf { it > 0L } ?: viewHistory.getSavedDuration(track.videoId),
            )
        }
    }

    /** What a skip has to respect about the one song it goes to. */
    suspend fun skipStored(track: MusicTrack) =
        MusicSkipPolicy.Stored(
            downloadedFile = downloadedUris(listOf(track))[track.videoId],
            resumePositionMs = resumePosition(track),
        )

    /** The history a play leaves when the player skipped to [track] by itself. */
    suspend fun recordSkip(track: MusicTrack) {
        if (!MusicIds.isOffYouTube(track.videoId)) playlistRepository.addToHistory(track)
        recordStart(track)
    }

    suspend fun recordStart(track: MusicTrack) =
        viewHistory.touchMusicEntry(
            videoId = track.videoId,
            duration = track.duration.toLong() * 1000,
            title = track.title,
            thumbnailUrl = track.thumbnailUrl,
            channelName = track.artist,
            channelId = track.channelId,
        )
}
