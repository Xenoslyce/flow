package io.github.aedev.flow.ui.screens.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.podcasts.PodcastEpisode
import io.github.aedev.flow.data.podcasts.PodcastFeed
import io.github.aedev.flow.data.podcasts.PodcastFeedParser
import io.github.aedev.flow.data.podcasts.PodcastResumePolicy
import io.github.aedev.flow.data.podcasts.PodcastStore
import io.github.aedev.flow.data.podcasts.PodcastSubscription
import io.github.aedev.flow.data.podcasts.youtube.YouTubePodcastRef
import io.github.aedev.flow.data.podcasts.youtube.YouTubePodcastSource
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

@HiltViewModel
class PodcastsViewModel
    @Inject
    constructor(
        private val store: PodcastStore,
        private val httpClient: OkHttpClient,
    ) : ViewModel() {
        private val view = MutableStateFlow(PodcastViewState())
        private val feedCache = mutableMapOf<String, PodcastFeed>()
        private val inFlight = mutableSetOf<String>()
        private val isPlaying = EnhancedMusicPlayerManager.playerState.map { it.isPlaying }.distinctUntilChanged()

        val uiState: StateFlow<PodcastsUiState> =
            combine(
                store.subscriptions(),
                store.positions(),
                view,
                EnhancedMusicPlayerManager.currentTrack.map { it?.videoId }.distinctUntilChanged(),
                isPlaying,
            ) { subscriptions, positions, state, currentId, playing ->
                PodcastsUiState(
                    source = state.source,
                    subscriptions = subscriptions,
                    positions = positions,
                    selectedFeedUrl = state.selectedFeedUrl,
                    episodes = state.feed.episodes,
                    loadingFeed = state.loadingFeed,
                    feedFailed = state.feedFailed,
                    subscribing = state.subscribing,
                    subscribeFailed = state.subscribeFailed,
                    currentEpisodeId = currentId,
                    isPlaying = playing,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PodcastsUiState())

        init {
            // Keeps the place of the episode playing from this list, so it resumes next time.
            combine(EnhancedMusicPlayerManager.currentTrack, EnhancedMusicPlayerManager.currentPosition, ::Pair)
                .sample(PROGRESS_SAVE_INTERVAL_MS)
                .onEach { (track, positionMs) ->
                    val episode =
                        view.value.feed.episodes
                            .firstOrNull { it.id == track?.videoId } ?: return@onEach
                    saveProgress(episode, positionMs)
                }.launchIn(viewModelScope)
        }

        fun togglePlayPause() = EnhancedMusicPlayerManager.togglePlayPause()

        fun subscribe(rawInput: String) {
            val input = rawInput.trim()
            val resolved =
                when (view.value.source) {
                    PodcastSource.RSS -> {
                        val withScheme = if (input.contains("://")) input else "https://$input"
                        withScheme.toHttpUrlOrNull()?.let { ResolvedFeed(key = it.toString(), titleFallback = it.host) }
                    }

                    PodcastSource.YOUTUBE -> {
                        YouTubePodcastRef.parse(input)?.let { ResolvedFeed(key = it.key, titleFallback = it.key) }
                    }
                }
            if (resolved == null) {
                view.update { it.copy(subscribeFailed = true) }
                return
            }
            val key = resolved.key
            if (key in inFlight) return
            inFlight += key
            view.update { it.copy(subscribing = true, subscribeFailed = false) }
            viewModelScope.launch {
                val feed =
                    try {
                        fetchFeed(key)
                    } finally {
                        inFlight -= key
                    }
                view.update { it.copy(subscribing = false) }
                if (feed == null) {
                    view.update { it.copy(subscribeFailed = true) }
                    return@launch
                }
                feedCache[key] = feed
                store.subscribe(
                    PodcastSubscription(
                        feedUrl = key,
                        title = feed.title.ifBlank { resolved.titleFallback },
                        description = feed.description,
                        artworkUrl = feed.artworkUrl,
                        addedAtMillis = System.currentTimeMillis(),
                    ),
                )
                view.update {
                    it.copy(
                        selectedFeedUrl = key,
                        feed = feed,
                        loadingFeed = false,
                        feedFailed = false,
                    )
                }
            }
        }

        fun setSource(source: PodcastSource) {
            if (view.value.source == source) return
            view.update { it.copy(source = source, subscribeFailed = false) }
        }

        fun selectFeed(feedUrl: String) {
            if (view.value.selectedFeedUrl == feedUrl && !view.value.feedFailed) return
            view.update {
                it.copy(
                    selectedFeedUrl = feedUrl,
                    feed = PodcastFeed.EMPTY,
                    loadingFeed = true,
                    feedFailed = false,
                )
            }
            loadFeed(feedUrl)
        }

        fun unsubscribe(feedUrl: String) {
            viewModelScope.launch { store.unsubscribe(feedUrl) }
            feedCache.remove(feedUrl)
            if (view.value.selectedFeedUrl == feedUrl) {
                view.update {
                    it.copy(
                        selectedFeedUrl = null,
                        feed = PodcastFeed.EMPTY,
                        loadingFeed = false,
                        feedFailed = false,
                    )
                }
            }
        }

        fun refresh() {
            val feedUrl = view.value.selectedFeedUrl ?: return
            loadFeed(feedUrl, force = true)
        }

        fun clearSubscribeError() {
            if (view.value.subscribeFailed) view.update { it.copy(subscribeFailed = false) }
        }

        fun saveProgress(
            episode: PodcastEpisode,
            positionMs: Long,
        ) {
            val position = PodcastResumePolicy.capture(episode, positionMs, System.currentTimeMillis())
            viewModelScope.launch {
                when {
                    position != null -> store.savePosition(position)

                    // Played to the end: drop the old place so it starts from the top next time.
                    positionMs > 0L && episode.durationMs > 0L -> store.clearPosition(episode.id)
                }
            }
        }

        fun clearProgress(episodeId: String) {
            viewModelScope.launch { store.clearPosition(episodeId) }
        }

        private fun loadFeed(
            feedUrl: String,
            force: Boolean = false,
        ) {
            if (!force) {
                feedCache[feedUrl]?.let { cached ->
                    view.update { it.copy(feed = cached, loadingFeed = false, feedFailed = false) }
                    return
                }
            }
            if (feedUrl in inFlight || view.value.selectedFeedUrl != feedUrl) return
            inFlight += feedUrl
            view.update { it.copy(loadingFeed = true, feedFailed = false) }
            viewModelScope.launch {
                val feed = fetchFeed(feedUrl)
                inFlight -= feedUrl
                if (feed != null) feedCache[feedUrl] = feed
                if (view.value.selectedFeedUrl == feedUrl) {
                    view.update {
                        it.copy(
                            feed = feed ?: PodcastFeed.EMPTY,
                            loadingFeed = false,
                            feedFailed = feed == null,
                        )
                    }
                }
            }
        }

        private suspend fun fetchFeed(feedUrl: String): PodcastFeed? =
            withContext(PerformanceDispatcher.networkIO) {
                val youtubeRef = YouTubePodcastRef.fromKey(feedUrl)
                if (youtubeRef != null) {
                    YouTubePodcastSource.load(youtubeRef)
                } else {
                    try {
                        val request = Request.Builder().url(feedUrl).build()
                        httpClient.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) {
                                null
                            } else {
                                PodcastFeedParser.parse(response.body?.string().orEmpty()).takeIf { it.episodes.isNotEmpty() }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }
    }

private data class ResolvedFeed(
    val key: String,
    val titleFallback: String = "",
)

private const val PROGRESS_SAVE_INTERVAL_MS = 15_000L
