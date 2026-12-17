package io.github.aedev.flow.player.queue

import io.github.aedev.flow.data.music.model.MusicTrack

enum class ProjectionDrift {
    VIDEO_ID,
    MODEL_HAS_MORE,
    MANAGER_HAS_MORE,
}

data class QueueProjectionMismatch(
    val index: Int,
    val drift: ProjectionDrift,
    val expectedVideoId: String?,
    val actualVideoId: String?,
)

data class QueueShadowComparison(
    val matches: Boolean,
    val mismatch: QueueProjectionMismatch? = null,
)

/**
 * Projection and shadow comparison between the occurrence model and the legacy `List<MusicTrack>`
 * queue manager projection (ULTRA-024 Q1, Astra §1). Pure and read-only: shadow rollout compares
 * after every manager operation and disables destructive trims on any disagreement.
 */
object QueueProjection {
    fun logicalTracks(entries: List<QueueOccurrence>): List<MusicTrack> = entries.map { it.track }

    fun playableTracks(entries: List<QueueOccurrence>): List<MusicTrack> = entries.map { it.playable }

    /** Compares the ordered video-id projection (logical by default, or playable for source copies). */
    fun compare(
        entries: List<QueueOccurrence>,
        managerTracks: List<MusicTrack>,
        playable: Boolean = false,
    ): QueueShadowComparison {
        val expected = if (playable) playableTracks(entries) else logicalTracks(entries)
        val common = minOf(expected.size, managerTracks.size)
        for (index in 0 until common) {
            val want = expected[index].videoId
            val got = managerTracks[index].videoId
            if (want != got) {
                return QueueShadowComparison(
                    matches = false,
                    mismatch = QueueProjectionMismatch(index, ProjectionDrift.VIDEO_ID, want, got),
                )
            }
        }
        if (expected.size > managerTracks.size) {
            return QueueShadowComparison(
                matches = false,
                mismatch =
                    QueueProjectionMismatch(
                        index = common,
                        drift = ProjectionDrift.MODEL_HAS_MORE,
                        expectedVideoId = expected[common].videoId,
                        actualVideoId = null,
                    ),
            )
        }
        if (expected.size < managerTracks.size) {
            return QueueShadowComparison(
                matches = false,
                mismatch =
                    QueueProjectionMismatch(
                        index = common,
                        drift = ProjectionDrift.MANAGER_HAS_MORE,
                        expectedVideoId = null,
                        actualVideoId = managerTracks[common].videoId,
                    ),
            )
        }
        return QueueShadowComparison(matches = true)
    }

    /**
     * Resolves drift direction for a mismatch: expected longer means the manager lost occurrences
     * the model admitted; expected shorter means the manager holds entries the model has not seen.
     */
    fun classification(mismatch: QueueProjectionMismatch): String =
        when (mismatch.drift) {
            ProjectionDrift.VIDEO_ID -> "ORDER_OR_TRACK_DRIFT"
            ProjectionDrift.MODEL_HAS_MORE -> "MANAGER_LOST_OCCURRENCE"
            ProjectionDrift.MANAGER_HAS_MORE -> "MANAGER_EXTRA_OCCURRENCE"
        }
}
