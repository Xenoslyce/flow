package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicTrack

/** Fork: how the listener chose a song that radio's next picks lean toward. */
enum class RadioLeanKind {
    /** Queued with Play next or Add to queue. */
    ADDED,

    /** Played again: from its start, or by going back to it in the queue. */
    REPLAYED,
}

/** Fork: a song the listener chose themself, and how. */
data class RadioLean(
    val track: MusicTrack,
    val kind: RadioLeanKind,
)

/**
 * Fork: the rules for leaning radio toward a song the listener chose ([RadioLeans]). A few songs
 * like it play right after it, ahead of radio's other waiting picks, which move back rather than
 * leave; each says why it is there.
 */
internal object RadioLeaning {
    /** Songs a lean adds: enough to notice, few enough that the radio stays the radio. */
    const val PICKS = 3

    /** How much of a song has to have played for starting it over to count as playing it again. */
    const val REPLAY_AFTER_MS = 30_000L

    /** How near the start a seek has to land to count as starting the song over. */
    const val RESTART_WITHIN_MS = 2_000L

    /** [picks] named as following [lean]'s song. */
    fun marked(
        picks: List<RadioPick>,
        lean: RadioLean,
    ): List<RadioPick> = picks.map { it.copy(why = it.why.copy(about = lean.track.title, leanedOn = lean.kind)) }

    /**
     * Whether a seek played a song again: back to an earlier entry of the queue, or this one from
     * its start once a good part of it had played. A seek forward never does.
     */
    fun isReplay(
        oldIndex: Int,
        oldPositionMs: Long,
        newIndex: Int,
        newPositionMs: Long,
    ): Boolean =
        when {
            newIndex < oldIndex -> true
            newIndex > oldIndex -> false
            else -> newPositionMs <= RESTART_WITHIN_MS && oldPositionMs >= REPLAY_AFTER_MS
        }

    /**
     * The queue positions, in order, of radio's own picks waiting after [after]: the ones a lean's
     * songs go in front of. The listener's own songs keep their places.
     */
    fun waiting(
        queueIds: List<String>,
        radioIds: Collection<String>,
        after: Int,
    ): List<Int> {
        // Occurrence-aware (ULTRA-024): the radio owns at most as many queued copies of a song
        // as it appended; a manual duplicate beyond that count is the listener's, not radio's.
        val remaining = radioIds.groupingBy { it }.eachCount().toMutableMap()
        return queueIds.indices.filter { index ->
            if (index <= after) {
                false
            } else {
                val left = remaining[queueIds[index]] ?: 0
                if (left > 0) {
                    remaining[queueIds[index]] = left - 1
                    true
                } else {
                    false
                }
            }
        }
    }

    /** Where a lean's song sits: its first entry after the song playing, else the song playing. */
    fun anchor(
        queueIds: List<String>,
        currentIndex: Int,
        songId: String,
    ): Int = queueIds.indices.firstOrNull { it > currentIndex && queueIds[it] == songId } ?: currentIndex
}
