package io.github.aedev.flow.data.local.dao

/**
 * Writes planned moves in two phases: every source row first steps to a scratch position far
 * below any stored one, so no final position is ever occupied mid-flight, then steps home.
 */
internal suspend fun PlaylistDao.applyPlaylistMoves(
    playlistId: String,
    moves: List<PlaylistMove>,
) {
    moves.forEach { updatePlaylistVideoPositionAt(playlistId, it.fromPosition, Long.MIN_VALUE + it.fromPosition) }
    moves.forEach { updatePlaylistVideoPositionAt(playlistId, Long.MIN_VALUE + it.fromPosition, it.toPosition) }
}

/**
 * The moves a reorder has to write to store [wantedIds] as a playlist's order. Occurrences match
 * in order (the byte-identical second copy is its own row). When [current] sits at 0 to n-1 and
 * holds the same occurrences, only rows whose index changed are returned, so moving one video
 * writes just the range it crossed. Anything else, such as legacy negative or gapped positions,
 * gets every matched row renumbered. Wanted videos with no stored occurrence are ignored here;
 * callers pass a permutation of the stored videos.
 */
internal fun changedPositions(
    current: List<PlaylistVideoPosition>,
    wantedIds: List<String>,
): List<PlaylistMove> {
    val storedById = HashMap<String, ArrayDeque<Long>>()
    current.forEach { storedById.getOrPut(it.videoId) { ArrayDeque() }.addLast(it.position) }
    val matched =
        wantedIds.mapIndexedNotNull { index, videoId ->
            val from = storedById[videoId]?.removeFirstOrNull() ?: return@mapIndexedNotNull null
            PlaylistMove(videoId, from, index.toLong())
        }
    val contiguous = current.withIndex().all { (index, row) -> row.position == index.toLong() }
    val sameOccurrences =
        current.size == wantedIds.size &&
            current.map { it.videoId }.groupingBy { it }.eachCount() == wantedIds.groupingBy { it }.eachCount()
    if (!contiguous || !sameOccurrences) return matched
    return matched.filter { it.fromPosition != it.toPosition }
}
