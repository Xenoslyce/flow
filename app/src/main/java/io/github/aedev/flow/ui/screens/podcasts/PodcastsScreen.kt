package io.github.aedev.flow.ui.screens.podcasts

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.podcasts.PodcastEpisode
import io.github.aedev.flow.ui.components.layout.flowContentPadding
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowErrorState
import io.github.aedev.flow.ui.components.shared.FlowFeedProgress

const val PODCASTS_ROUTE = "podcasts"

/**
 * Podcast feeds. [onPlayEpisode] receives the episode and the position returned by the resume
 * policy, so the caller only has to start playback at that offset.
 */
@Composable
fun PodcastsScreen(
    onBackClick: () -> Unit,
    onPlayEpisode: (
        episode: PodcastEpisode,
        startPositionMs: Long,
        showTitle: String,
    ) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PodcastsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var feedUrl by rememberSaveable { mutableStateOf("") }

    Scaffold(
        modifier = modifier,
        topBar = {
            FlowTopBar(
                title = stringResource(R.string.podcasts_title),
                onBack = onBackClick,
                actions = {
                    if (state.selectedFeedUrl != null) {
                        IconButton(onClick = viewModel::refresh) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.action_refresh),
                            )
                        }
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            contentPadding = flowContentPadding(),
        ) {
            item(key = "add_feed") {
                PodcastAddFeedField(
                    url = feedUrl,
                    source = state.source,
                    onSourceChange = { source ->
                        feedUrl = ""
                        viewModel.setSource(source)
                    },
                    onUrlChange = { url ->
                        feedUrl = url
                        viewModel.clearSubscribeError()
                    },
                    onSubmit = { viewModel.subscribe(feedUrl) },
                    subscribing = state.subscribing,
                    failed = state.subscribeFailed,
                )
            }

            if (state.subscriptions.isEmpty()) {
                item(key = "empty_subscriptions") {
                    FlowEmptyState(
                        title = stringResource(R.string.podcast_no_subscriptions),
                        icon = Icons.Filled.Mic,
                    )
                }
            } else {
                items(items = state.subscriptions, key = { it.feedUrl }) { subscription ->
                    PodcastSubscriptionRow(
                        subscription = subscription,
                        selected = subscription.feedUrl == state.selectedFeedUrl,
                        onSelect = { viewModel.selectFeed(subscription.feedUrl) },
                        onUnsubscribe = { viewModel.unsubscribe(subscription.feedUrl) },
                    )
                }

                state.selectedFeedUrl?.let {
                    item(key = "episodes_header") {
                        Text(
                            text = stringResource(R.string.podcast_episodes),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    when {
                        state.loadingFeed -> {
                            item(key = "feed_loading") { FlowFeedProgress() }
                        }

                        state.feedFailed -> {
                            item(key = "feed_error") {
                                FlowErrorState(
                                    error = stringResource(R.string.error_failed_to_load_feed),
                                    onRetry = viewModel::refresh,
                                )
                            }
                        }

                        else -> {
                            items(items = state.episodes, key = { it.id }) { episode ->
                                val startPositionMs = state.startPosition(episode)
                                PodcastEpisodeRow(
                                    episode = episode,
                                    startPositionMs = startPositionMs,
                                    isCurrent = state.currentEpisodeId == episode.id,
                                    isPlaying = state.isPlaying,
                                    onTogglePlayback = viewModel::togglePlayPause,
                                    onOpenPlayer = onOpenPlayer,
                                    onPlay = {
                                        val showTitle =
                                            state.subscriptions
                                                .firstOrNull { it.feedUrl == state.selectedFeedUrl }
                                                ?.title
                                                .orEmpty()
                                        viewModel.startEpisode(episode, startPositionMs)
                                        onPlayEpisode(episode, startPositionMs, showTitle)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
