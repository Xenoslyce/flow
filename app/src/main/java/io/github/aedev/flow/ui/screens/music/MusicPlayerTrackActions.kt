package io.github.aedev.flow.ui.screens.music

import android.content.Context
import android.widget.Toast
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.OffYouTubeLikes
import io.github.aedev.flow.data.recommendation.music.PlayerIntent
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.data.scrobble.Scrobbler
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.radio.RadioLeanKind
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the player can do to a track besides playing it: like, hide its artist, queue and download. */
internal class MusicPlayerTrackActions(
    private val context: Context,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<MusicPlayerUiState>,
    private val playlistRepository: PlaylistRepository,
    private val likedVideosRepository: LikedVideosRepository,
    private val downloadManager: DownloadManager,
    private val musicBrain: MusicBrainEngine,
    private val playerPreferences: PlayerPreferences,
    private val scrobbler: Scrobbler,
    private val stationEngine: StationEngine? = null,
    private val offYouTubeLikes: OffYouTubeLikes? = null,
    private val onToggleLikeFailed: (() -> Unit)? = null,
) {
    fun toggleLike() {
        uiState.value.currentTrack?.let(::toggleLike)
    }

    /**
     * Likes or unlikes [trackToToggle], which need not be the playing song: a song's menu opens for
     * any song in a list, and its Like row reads that song's own state. The optimistic flip and its
     * rollback touch [MusicPlayerUiState.isLiked] only when the toggled song is the current one.
     */
    fun toggleLike(trackToToggle: MusicTrack) {
        val isCurrent = uiState.value.currentTrack?.videoId == trackToToggle.videoId
        val local = LocalMediaIds.isLocal(trackToToggle.videoId)

        // Optimistic only: the repository decides inside its edit and its flow corrects this if it landed the other way.
        val wasLiked = uiState.value.isLiked
        if (isCurrent) {
            uiState.update { it.copy(isLiked = !wasLiked) }
        }
        scope.launch(PerformanceDispatcher.diskIO) {
            val nowLiked =
                try {
                    likedVideosRepository.toggleLike(trackToToggle.videoId) {
                        LikedVideoInfo(
                            videoId = trackToToggle.videoId,
                            title = trackToToggle.title.takeUnless { it == trackToToggle.videoId }.orEmpty(),
                            thumbnail = trackToToggle.thumbnailUrl,
                            channelName = trackToToggle.artist,
                            isMusic = true,
                            channelId = trackToToggle.channelId.takeIf(String::isNotBlank),
                            durationSeconds = trackToToggle.duration,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("MusicLikeToggle", "Like toggle failed", e)
                    // Fork: rolled back only while the song is still the one playing, never onto the next song's heart.
                    if (isCurrent) {
                        uiState.update { if (it.currentTrack?.videoId == trackToToggle.videoId) it.copy(isLiked = wasLiked) else it }
                    }
                    announceToggleLikeFailed()
                    return@launch
                }
            // The like store is the truth from here; a favorites failure is logged, never rolled back over it.
            try {
                if (nowLiked) {
                    playlistRepository.addToFavorites(trackToToggle)
                } else {
                    playlistRepository.removeFromFavorites(trackToToggle.videoId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MusicLikeToggle", "Favorites sync after like toggle failed", e)
            }
            if (!local) {
                runLikeSideEffect { scrobbler.onLikeChanged(trackToToggle, nowLiked) }
            }
            runLikeSideEffect { stationEngine?.recordLike(trackToToggle, nowLiked) }
            if (nowLiked && MusicIds.isOffYouTube(trackToToggle.videoId)) {
                runLikeSideEffect { offYouTubeLikes?.learn(trackToToggle) }
            }
            if (nowLiked && !MusicIds.isOffYouTube(trackToToggle.videoId)) {
                runLikeSideEffect { musicBrain.onExplicitLike(trackToToggle) }
                // A paused, failed or cancelled download was the listener's own call, so a like never restarts it.
                runLikeSideEffect {
                    if (playerPreferences.autoDownloadLikedMusic.first() && !downloadManager.hasDownload(trackToToggle.videoId)) {
                        downloadManager.downloadTrack(trackToToggle)
                    }
                }
            }
        }
    }

    /**
     * Fork (Milestone 2): the player's thumbs-down on the playing song, or a second tap to take it back. Down means no: the
     * song leaves likes and favorites, sits out of radio and every mix until it's taken back, its artist takes one skip's
     * strike, and playback moves on to the next song.
     */
    fun toggleDislike() {
        val track = uiState.value.currentTrack ?: return
        val undo = uiState.value.isDisliked
        val wasLiked = uiState.value.isLiked
        uiState.update { it.copy(isDisliked = !undo, isLiked = it.isLiked && undo) }
        if (!undo) EnhancedMusicPlayerManager.playNext()
        scope.launch(PerformanceDispatcher.diskIO) {
            try {
                if (undo) {
                    likedVideosRepository.removeLikeState(track.videoId)
                } else {
                    likedVideosRepository.dislikeVideo(track.videoId)
                    if (wasLiked) unlikeEverywhere(track)
                }
                musicBrain.onIntentAsync(PlayerIntent.Disliked(track, on = !undo))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MusicDislike", "Dislike toggle failed", e)
                announceToggleLikeFailed()
            }
        }
    }

    private suspend fun unlikeEverywhere(track: MusicTrack) {
        runLikeSideEffect { playlistRepository.removeFromFavorites(track.videoId) }
        if (!LocalMediaIds.isLocal(track.videoId)) runLikeSideEffect { scrobbler.onLikeChanged(track, false) }
        runLikeSideEffect { stationEngine?.recordLike(track, false) }
    }

    /** A side effect of a landed like: logged on failure, so it never flips the UI back over the store. */
    private suspend fun runLikeSideEffect(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("MusicLikeToggle", "Like side effect failed", e)
        }
    }

    private suspend fun announceToggleLikeFailed() {
        val announce = onToggleLikeFailed
        if (announce != null) {
            announce()
        } else {
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.quick_action_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * "Not interested": benches this song for a month and soft-suppresses its artist for two
     * weeks. A second one while still suppressed escalates to a permanent block, mirrored from
     * the desktop two-layer feedback system.
     */
    fun notInterested(track: MusicTrack) {
        scope.launch(PerformanceDispatcher.diskIO) {
            musicBrain.notInterestedInTrack(track)
        }
    }

    /** "Don't recommend {artist}": an immediate permanent hard block, reversible in settings. */
    fun dontRecommendArtist(track: MusicTrack) {
        val primary = track.artists.firstOrNull()
        scope.launch(PerformanceDispatcher.diskIO) {
            musicBrain.blockArtist(
                primary?.id ?: track.channelId.takeIf { it.isNotBlank() },
                primary?.name ?: track.artist,
            )
        }
    }

    fun playNext(track: MusicTrack) {
        EnhancedMusicPlayerManager.playNextAutomixTrack(track)
        EnhancedMusicPlayerManager.leanRadio(track, RadioLeanKind.ADDED)
        queuedByHand(track)
        Toast.makeText(context, context.getString(R.string.play_next_toast), Toast.LENGTH_SHORT).show()
    }

    fun addToQueue(track: MusicTrack) {
        EnhancedMusicPlayerManager.addAutomixTrackToQueue(track)
        EnhancedMusicPlayerManager.leanRadio(track, RadioLeanKind.ADDED)
        queuedByHand(track)
        Toast.makeText(context, context.getString(R.string.added_to_queue_toast), Toast.LENGTH_SHORT).show()
    }

    /** A song queued by hand teaches the music engine (fork, Milestone 2 A8). */
    private fun queuedByHand(track: MusicTrack) =
        musicBrain.onIntentAsync(PlayerIntent.Queued(track, EnhancedMusicPlayerManager.currentTrack.value?.videoId))

    /** Queues [tracks] right after the current song, in the order given, with one confirmation. */
    fun playNext(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        tracks.asReversed().forEach { track ->
            EnhancedMusicPlayerManager.playNextAutomixTrack(track)
            queuedByHand(track)
        }
        // The radio carries on after the last of them.
        EnhancedMusicPlayerManager.leanRadio(tracks.last(), RadioLeanKind.ADDED)
        Toast.makeText(context, context.getString(R.string.play_next_toast), Toast.LENGTH_SHORT).show()
    }

    fun addToQueue(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        tracks.forEach { track ->
            EnhancedMusicPlayerManager.addAutomixTrackToQueue(track)
            queuedByHand(track)
        }
        EnhancedMusicPlayerManager.leanRadio(tracks.last(), RadioLeanKind.ADDED)
        Toast.makeText(context, context.getString(R.string.added_to_queue_toast), Toast.LENGTH_SHORT).show()
    }

    /** Downloads the songs not downloaded yet, with one message for all of them. */
    fun downloadTracks(tracks: List<MusicTrack>) {
        // Device files are already on the device and SoundCloud or Bandcamp songs only stream, so none of them download.
        val fresh =
            tracks
                .filterNot { MusicIds.isOffYouTube(it.videoId) }
                .filter { it.videoId !in uiState.value.downloadedTrackIds }
                .distinctBy { it.videoId }
        scope.launch {
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                val text =
                    if (fresh.isEmpty()) {
                        context.getString(R.string.songs_download_nothing_new)
                    } else {
                        context.resources.getQuantityString(R.plurals.songs_downloading, fresh.size, fresh.size)
                    }
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            }
            fresh.forEach { track ->
                try {
                    downloadManager.downloadTrack(track)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("MusicDownload", "Download start exception", e)
                }
            }
        }
    }

    fun downloadTrack(track: MusicTrack? = null) {
        val trackToDownload = track ?: uiState.value.currentTrack ?: return

        if (MusicIds.isOffYouTube(trackToDownload.videoId)) {
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.songs_download_nothing_new), Toast.LENGTH_SHORT).show()
            }
            return
        }

        if (uiState.value.downloadedTrackIds.contains(trackToDownload.videoId)) {
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.already_downloaded_toast), Toast.LENGTH_SHORT).show()
            }
            return
        }

        scope.launch {
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.download_started_toast), Toast.LENGTH_SHORT).show()
            }

            try {
                downloadManager.downloadTrack(trackToDownload)
            } catch (e: Exception) {
                android.util.Log.e("MusicDownload", "Download start exception", e)
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val msg = context.getString(R.string.download_error_toast, e.message ?: "")
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun removeDownloadTrack(track: MusicTrack? = null) {
        val trackToRemove = track ?: uiState.value.currentTrack ?: return

        // Off-YouTube tracks never show the remove row, but a direct call still removes nothing.
        if (MusicIds.isOffYouTube(trackToRemove.videoId)) return

        if (!uiState.value.downloadedTrackIds.contains(trackToRemove.videoId)) return

        scope.launch {
            try {
                downloadManager.deleteDownload(trackToRemove.videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MusicDownload", "Download removal exception", e)
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val msg = context.getString(R.string.download_error_toast, e.message ?: "")
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.download_deleted), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
