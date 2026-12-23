package io.github.aedev.flow.ui.screens.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.podcasts.PodcastEpisode
import io.github.aedev.flow.data.podcasts.PodcastFeed
import io.github.aedev.flow.data.podcasts.PodcastFeeds
import io.github.aedev.flow.data.podcasts.PodcastStore
import io.github.aedev.flow.data.podcasts.PodcastSubscription
import io.github.aedev.flow.data.podcasts.youtube.YouTubePodcastRef
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject

/**
 * The podcast list: followed feeds, the selected feed's episodes and where each one stopped. The
 * player keeps an episode's place itself ([PodcastStore.keepPlace]), so leaving this screen loses nothing.
 */
@HiltViewModel
class PodcastsViewModel
    @Inject
    constructor(
        private val store: PodcastStore,
        private val feeds: PodcastFeeds,
    ) : ViewModel() {
        private val view = MutableStateFlow(PodcastViewState())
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

        fun togglePlayPause() = EnhancedMusicPlayerManager.togglePlayPause()

        /** [episode] is about to play from [startPositionMs]: the player keeps its place from here on. */
        fun startEpisode(
            episode: PodcastEpisode,
            startPositionMs: Long,
        ) {
            viewModelScope.launch { store.startEpisode(episode, startPositionMs) }
        }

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
                        feeds.load(key, refresh = true)
                    } finally {
                        inFlight -= key
                    }
                view.update { it.copy(subscribing = false, subscribeFailed = feed == null) }
                if (feed == null) return@launch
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
            feeds.forget(feedUrl)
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

        private fun loadFeed(
            feedUrl: String,
            force: Boolean = false,
        ) {
            if (feedUrl in inFlight || view.value.selectedFeedUrl != feedUrl) return
            inFlight += feedUrl
            view.update { it.copy(loadingFeed = true, feedFailed = false) }
            viewModelScope.launch {
                val feed =
                    try {
                        feeds.load(feedUrl, refresh = force)
                    } finally {
                        inFlight -= feedUrl
                    }
                if (view.value.selectedFeedUrl == feedUrl) {
                    view.update {
                        // Fork: a failed pull-to-refresh keeps the episodes already showing.
                        val kept = it.feed.takeIf { shown -> feed == null && force && shown != PodcastFeed.EMPTY }
                        it.copy(
                            feed = feed ?: kept ?: PodcastFeed.EMPTY,
                            loadingFeed = false,
                            feedFailed = feed == null && kept == null,
                        )
                    }
                }
            }
        }
    }

private data class ResolvedFeed(
    val key: String,
    val titleFallback: String = "",
)
