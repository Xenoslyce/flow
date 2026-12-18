package io.github.aedev.flow.data.local.dao

/** One row changing place: the row at [fromPosition] takes [toPosition]. */
internal data class PlaylistMove(
    val videoId: String,
    val fromPosition: Long,
    val toPosition: Long,
)

/** The writes that turn a playlist's stored rows into a wanted order. Rows not named here are left as they are. */
internal data class PlaylistSyncPlan(
    val removePositions: List<Long>,
    val insert: List<PlaylistVideoPosition>,
    val move: List<PlaylistMove>,
) {
    val isEmpty: Boolean get() = removePositions.isEmpty() && insert.isEmpty() && move.isEmpty()
}

/**
 * Plans making a playlist hold exactly [wantedIds], at positions 0 to n-1. Occurrences match in
 * order: the k-th stored copy of a video moves to the k-th wanted copy, and only its position is
 * written (when it differs), so dates added stay. Extra wanted occurrences are inserted; extra
 * stored occurrences are removed by position.
 */
internal fun planPlaylistSync(
    current: List<PlaylistVideoPosition>,
    wantedIds: List<String>,
): PlaylistSyncPlan {
    val storedById = HashMap<String, ArrayDeque<Long>>()
    current.forEach { storedById.getOrPut(it.videoId) { ArrayDeque() }.addLast(it.position) }

    val insert = ArrayList<PlaylistVideoPosition>()
    val move = ArrayList<PlaylistMove>()
    wantedIds.forEachIndexed { index, videoId ->
        val position = index.toLong()
        val from = storedById[videoId]?.removeFirstOrNull()
        when {
            from == null -> insert += PlaylistVideoPosition(videoId, position)
            from != position -> move += PlaylistMove(videoId, from, position)
        }
    }
    val removePositions = storedById.values.flatten().sorted()
    return PlaylistSyncPlan(
        removePositions = removePositions,
        insert = insert,
        move = move,
    )
}
