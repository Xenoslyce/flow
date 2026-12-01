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
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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

        val uiState: StateFlow<PodcastsUiState> =
            combine(store.subscriptions(), store.positions(), view) { subscriptions, positions, state ->
                PodcastsUiState(
                    subscriptions = subscriptions,
                    positions = positions,
                    selectedFeedUrl = state.selectedFeedUrl,
                    episodes = state.feed.episodes,
                    loadingFeed = state.loadingFeed,
                    feedFailed = state.feedFailed,
                    subscribing = state.subscribing,
                    subscribeFailed = state.subscribeFailed,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PodcastsUiState())

        fun subscribe(rawUrl: String) {
            val httpUrl = rawUrl.trim().toHttpUrlOrNull()
            if (httpUrl == null) {
                view.update { it.copy(subscribeFailed = true) }
                return
            }
            val url = httpUrl.toString()
            if (url in inFlight) return
            view.update { it.copy(subscribing = true, subscribeFailed = false) }
            viewModelScope.launch {
                val feed = fetchFeed(url)
                view.update { it.copy(subscribing = false) }
                if (feed == null) {
                    view.update { it.copy(subscribeFailed = true) }
                    return@launch
                }
                feedCache[url] = feed
                store.subscribe(
                    PodcastSubscription(
                        feedUrl = url,
                        title = feed.title.ifBlank { httpUrl.host },
                        description = feed.description,
                        artworkUrl = feed.artworkUrl,
                        addedAtMillis = System.currentTimeMillis(),
                    ),
                )
                view.update {
                    it.copy(
                        selectedFeedUrl = url,
                        feed = feed,
                        loadingFeed = false,
                        feedFailed = false,
                    )
                }
            }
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
            val position = PodcastResumePolicy.capture(episode, positionMs, System.currentTimeMillis()) ?: return
            viewModelScope.launch { store.savePosition(position) }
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
