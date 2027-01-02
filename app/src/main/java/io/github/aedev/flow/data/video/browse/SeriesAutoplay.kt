package io.github.aedev.flow.data.video.browse

import android.util.Log
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedPlayerManager
import io.github.aedev.flow.player.GlobalPlayerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Jan 2, Milestone 2 B2): series play like series. Once the episode you chose plays, the next one (by season and
 * number) is found the way the one you chose was and queued right after it, so the player's own queue autoplay starts it
 * when this one ends; the chain carries on while you stay on the series, and stops the moment something else plays. Each
 * episode that starts is kept as the one you were on, for this run of the app: keeping it past a restart needs a new store,
 * which waits on the owner (a store added to BackupRulesTest edits an existing test). The official YouTube fallback is the
 * only playback this covers, as it is the only one the app ships with.
 */
@Singleton
class SeriesAutoplay
    @Inject
    constructor(
        private val facade: EpisodePlaybackFacade,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private var job: Job? = null
        private val lastEpisodes = ConcurrentHashMap<String, OnlineEpisodeRequest>()

        /** The episode of the series [titleKey] you were last on in this run of the app, if you watched it. */
        fun lastEpisode(titleKey: String): OnlineEpisodeRequest? = lastEpisodes[titleKey]

        /** [videoId] is [episode] of [title]; nothing happens until it plays, and a newer call replaces this one. */
        fun follow(
            title: OnlineTitle,
            episode: OnlineEpisodeRequest,
            videoId: String,
        ) {
            if (title.kind != OnlineMediaKind.SERIES || title.episodes.isEmpty()) return
            synchronized(this) {
                job?.cancel()
                job = scope.launch { chain(title, episode, videoId) }
            }
        }

        private suspend fun chain(
            title: OnlineTitle,
            first: OnlineEpisodeRequest,
            firstId: String,
        ) {
            var episode = first
            var playing = firstId
            GlobalPlayerState.currentVideo.first { it?.id == playing }
            while (true) {
                lastEpisodes[title.catalogKey] = episode
                val next = nextEpisode(title.episodes, episode) ?: return
                val video = resolve(title, next) ?: return
                withContext(Dispatchers.Main) {
                    val player = EnhancedPlayerManager.getInstance()
                    if (player.queueVideos.value.none { it.id == video.id }) player.addVideoToQueueNext(video)
                }
                val moved = GlobalPlayerState.currentVideo.first { it != null && it.id != playing }
                if (moved?.id != video.id) return
                episode = next
                playing = video.id
            }
        }

        private suspend fun resolve(
            title: OnlineTitle,
            episode: OnlineEpisodeRequest,
        ) = try {
            facade.planEpisodePlayback(title, episode).playable?.watchVideo()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w(TAG, "Next episode not found: ${error.message}")
            null
        }

        private companion object {
            const val TAG = "SeriesAutoplay"
        }
    }
