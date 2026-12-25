package io.github.aedev.flow.ui.screens.home

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.FeedExclusions

internal const val FORGOTTEN_SUBSCRIPTIONS_MAX = 8

/**
 * Older uploads from followed channels that have no card on the current Home feed. Pick one per
 * forgotten channel, oldest first, with no extra network or ranking work.
 */
internal fun forgottenSubscriptionPicks(
    storedFeed: List<Video>,
    currentFeed: List<Video>,
    watchedIds: Set<String>,
    exclusions: FeedExclusions,
    max: Int = FORGOTTEN_SUBSCRIPTIONS_MAX,
): List<Video> {
    if (storedFeed.isEmpty() || max <= 0) return emptyList()
    val currentIds = currentFeed.mapTo(HashSet()) { it.id }
    val currentChannels = currentFeed.mapTo(HashSet()) { it.channelId }
    return storedFeed
        .asSequence()
        .filter { it.channelId.isNotBlank() && it.channelId !in currentChannels }
        .filter { it.id !in currentIds && it.id !in watchedIds }
        .filter {
            it.isPlayable &&
                !it.isLive &&
                !it.isUpcoming &&
                !it.isScheduledLive &&
                !it.isShort &&
                it.membersOnlyText == null
        }.filterNot { exclusions.hidesFromRecommendations(it) }
        .distinctBy { it.id }
        .toList()
        .groupBy { it.channelId }
        .values
        .mapNotNull { uploads -> uploads.minByOrNull { it.timestamp } }
        .sortedBy { it.timestamp }
        .take(max)
}
