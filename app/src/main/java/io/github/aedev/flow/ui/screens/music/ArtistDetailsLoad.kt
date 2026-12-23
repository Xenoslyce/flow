package io.github.aedev.flow.ui.screens.music

import io.github.aedev.flow.data.local.SubscriptionRepository
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.musicArtistKey
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

private const val ARTIST_TIMEOUT_MS = 10_000L

/**
 * Fork: an artist page's details, the listening history with that artist, and which of its "fans also like"
 * artists the user plays (local reads). Each ask replaces the one before and the state names the artist it was
 * for ([MusicUiState.artistRequestId]), so a slower answer for an artist opened earlier never lands on the page
 * now open, and a page never draws another artist's details on the way back.
 */
internal class ArtistDetailsLoad(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<MusicUiState>,
    private val subscriptions: SubscriptionRepository,
    private val brain: MusicBrainEngine,
) {
    private var job: Job? = null

    fun fetch(channelId: String) {
        job?.cancel()
        uiState.update {
            it.copy(
                isArtistLoading = true,
                artistLoadFailed = false,
                artistRequestId = channelId,
                artistDetails = null,
                artistInsights = null,
                knownRelatedArtistIds = emptySet(),
            )
        }
        job =
            scope.launch(PerformanceDispatcher.networkIO) {
                supervisorScope {
                    val detailsDeferred =
                        async(PerformanceDispatcher.networkIO) {
                            withTimeoutOrNull(ARTIST_TIMEOUT_MS) { YouTubeMusicService.fetchArtistDetails(channelId) }
                        }
                    val subscriptionDeferred =
                        async(PerformanceDispatcher.diskIO) { subscriptions.isSubscribed(channelId).firstOrNull() ?: false }
                    val details = detailsDeferred.await()
                    val isSubscribed = subscriptionDeferred.await()
                    val insights = details?.let { brain.artistInsights(channelId, it.name) }
                    val knownRelated =
                        details
                            ?.relatedArtists
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { related ->
                                val known = brain.listenedArtistKeys()
                                related
                                    .filter { artist ->
                                        val key = musicArtistKey(artist.channelId.takeIf { it.isNotBlank() }, artist.name)
                                        key in known || artist.name.trim().lowercase() in known
                                    }.mapTo(HashSet()) { it.channelId }
                            }.orEmpty()
                    uiState.update {
                        if (it.artistRequestId != channelId) {
                            it
                        } else {
                            it.copy(
                                isArtistLoading = false,
                                artistLoadFailed = details == null,
                                artistDetails = details?.copy(isSubscribed = isSubscribed),
                                artistInsights = insights,
                                knownRelatedArtistIds = knownRelated,
                            )
                        }
                    }
                }
            }
    }
}
