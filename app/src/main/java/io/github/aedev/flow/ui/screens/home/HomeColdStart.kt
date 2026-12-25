package io.github.aedev.flow.ui.screens.home

import androidx.compose.runtime.Immutable
import io.github.aedev.flow.data.model.Video

/** Fewer cached cards than this is not worth showing at launch: the skeleton waits for the new feed. */
internal const val MIN_CACHED_CARDS = 6

/** The new feed is added after the cached cards once the viewer is this close to their end. */
internal const val PENDING_APPEND_LOOKAHEAD = 4

/**
 * The feed wave 1 built while the cached feed was on screen at launch. It never replaces those
 * cards on its own (#1447): the New videos button applies it, or it follows the cached cards.
 */
@Immutable
data class HomePendingFeed(
    val videos: List<Video>,
    val shorts: List<Video>,
    val origins: Map<String, HomeCardOrigin>,
    val forgottenSubscriptions: List<Video> = emptyList(),
)

/** The cached cards worth showing at launch: those the viewer never had on screen, or none at all. */
internal fun unseenCachedCards(
    cached: List<Video>,
    wasShown: (String) -> Boolean,
): List<Video> = cached.filterNot { wasShown(it.id) }.takeIf { it.size >= MIN_CACHED_CARDS }.orEmpty()

/**
 * The cached cards shown at launch. Online, only [unseenCachedCards]. With no network no new feed is
 * coming to replace them, so the whole cached feed comes back, seen or not: old cards beat an error.
 */
internal fun cachedCardsAtLaunch(
    cached: List<Video>,
    isOnline: Boolean,
    wasShown: (String) -> Boolean,
): List<Video> = if (isOnline) unseenCachedCards(cached, wasShown) else cached

/**
 * The feed after the New videos button: the new cards first, then what late merges added below the
 * cached ones. The cached cards themselves go.
 */
internal fun feedWithPendingApplied(
    onScreen: List<Video>,
    cachedIds: Set<String>,
    pending: List<Video>,
): List<Video> = (pending + onScreen.filterNot { it.id in cachedIds }).distinctBy { it.id }

/** The feed with the new cards after everything on screen, which stays where it is. */
internal fun feedWithPendingAppended(
    onScreen: List<Video>,
    pending: List<Video>,
): List<Video> = (onScreen + pending).distinctBy { it.id }

/**
 * Fork: this state without [videoId] and without [channelId]'s videos, the held feed included, so a Not
 * interested, a block or an unsubscribe made while a feed is held doesn't come back when it is shown.
 */
internal fun HomeUiState.without(
    videoId: String?,
    channelId: String? = null,
): HomeUiState {
    val keep = { video: Video -> video.id != videoId && (channelId == null || video.channelId != channelId) }
    return copy(
        videos = videos.filter(keep),
        shorts = shorts.filter(keep),
        forgottenSubscriptions = forgottenSubscriptions.filter(keep),
        pendingFeed =
            pendingFeed?.let {
                it.copy(
                    videos = it.videos.filter(keep),
                    shorts = it.shorts.filter(keep),
                    forgottenSubscriptions = it.forgottenSubscriptions.filter(keep),
                )
            },
    )
}

internal fun nearsEndOfFeed(
    lastVisibleIndex: Int,
    itemCount: Int,
): Boolean = itemCount > 0 && lastVisibleIndex >= itemCount - PENDING_APPEND_LOOKAHEAD

internal fun HomeUiState.withSettledPendingFeed(
    cachedIds: Set<String>,
    watchedIds: Set<String>,
    append: Boolean,
): HomeUiState {
    val pending = pendingFeed ?: return this
    val previousVideos = videos
    val settledVideos =
        if (append) {
            feedWithPendingAppended(previousVideos, pending.videos)
        } else {
            feedWithPendingApplied(previousVideos, cachedIds, pending.videos)
        }.filterWatched(watchedIds)
    val settledOrigins =
        if (append) {
            val priorDisplayedIds = previousVideos.mapTo(HashSet()) { it.id }
            val pendingWins =
                pending.origins.filterKeys { id ->
                    id !in priorDisplayedIds || id !in origins
                }
            origins + pendingWins
        } else {
            origins + pending.origins
        }
    val shownIds = settledVideos.mapTo(HashSet()) { it.id }
    val shownChannels = settledVideos.mapTo(HashSet()) { it.channelId }
    return copy(
        videos = settledVideos,
        shorts = pending.shorts,
        origins = settledOrigins,
        forgottenSubscriptions =
            pending.forgottenSubscriptions.filterNot {
                it.id in watchedIds || it.id in shownIds || it.channelId in shownChannels
            },
        pendingFeed = null,
    )
}
