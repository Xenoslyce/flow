package io.github.aedev.flow.ui.screens.playlists

import io.github.aedev.flow.data.model.Video
import kotlin.random.Random

internal fun Video.canPickFromWatchLater(): Boolean =
    id.isNotBlank() &&
        isPlayable &&
        !isUpcoming &&
        !isScheduledLive &&
        membersOnlyText == null &&
        (isLive || duration > 0)

/**
 * Picks a random eligible saved video. When watch-progress evidence marks some videos watched,
 * non-watched/unfinished videos are preferred; the previous pick is avoided unless it is the only
 * candidate left.
 */
internal fun pickWatchLaterVideo(
    videos: List<Video>,
    isWatched: (Video) -> Boolean = { false },
    previousId: String? = null,
    random: Random = Random.Default,
): Video? {
    val eligible =
        videos
            .asSequence()
            .filter { it.canPickFromWatchLater() }
            .distinctBy { it.id }
            .toList()
    if (eligible.isEmpty()) return null
    val preferred = eligible.filterNot(isWatched)
    val tiers = if (preferred.isEmpty()) listOf(eligible) else listOf(preferred, eligible)
    val pool =
        tiers.firstNotNullOfOrNull { tier -> tier.filter { it.id != previousId }.takeIf { it.isNotEmpty() } }
            ?: preferred.takeIf { it.isNotEmpty() }
            ?: eligible
    return pool[random.nextInt(pool.size)]
}
