package io.github.aedev.flow.player.queue

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Shadow projection comparison (ULTRA-024 Q1): ordered video-id projection and drift classification. */
class QueueProjectionTest {
    private fun track(
        id: String,
        title: String = id,
    ) = MusicTrack(videoId = id, title = title, artist = "Artist", thumbnailUrl = "", duration = 180)

    private val lease = QueueLease("profile", "queue", "session")

    @Test
    fun `logical and playable projections show substituted source copies`() {
        val model = QueueOccurrenceModel.create(lease)
        model.insertManual(track("m"))
        model.admit(
            model.ticket(1),
            listOf(QueuePick(pickId = 1, track = track("r"), playable = track("alt"))),
            expectedRevision = model.revision,
        )

        val entries = model.entries()
        val manager = model.entries().map { it.track }

        assertThat(QueueProjection.logicalTracks(entries).map { it.videoId }).containsExactly("m", "r").inOrder()
        assertThat(QueueProjection.playableTracks(entries).map { it.videoId }).containsExactly("m", "alt").inOrder()
        assertThat(QueueProjection.compare(entries, manager).matches).isTrue()
        val playableDrift = QueueProjection.compare(entries, manager, playable = true)
        assertThat(playableDrift.matches).isFalse()
        assertThat(playableDrift.mismatch?.drift).isEqualTo(ProjectionDrift.VIDEO_ID)
        assertThat(playableDrift.mismatch?.index).isEqualTo(1)
    }

    @Test
    fun `compare detects order drift, lost occurrences and extra manager entries without mutating`() {
        val model = QueueOccurrenceModel.create(lease)
        model.insertManual(track("a"))
        model.insertManual(track("b"))
        model.insertManual(track("c"))
        val before = model.snapshot()
        val entries = model.entries()

        val reordered = QueueProjection.compare(entries, listOf(track("a"), track("c"), track("b")))
        assertThat(reordered.matches).isFalse()
        assertThat(reordered.mismatch).isEqualTo(QueueProjectionMismatch(1, ProjectionDrift.VIDEO_ID, "b", "c"))
        assertThat(QueueProjection.classification(reordered.mismatch!!)).isEqualTo("ORDER_OR_TRACK_DRIFT")

        val lost = QueueProjection.compare(entries, listOf(track("a"), track("b")))
        assertThat(lost.mismatch).isEqualTo(QueueProjectionMismatch(2, ProjectionDrift.MODEL_HAS_MORE, "c", null))
        assertThat(QueueProjection.classification(lost.mismatch!!)).isEqualTo("MANAGER_LOST_OCCURRENCE")

        val extra = QueueProjection.compare(entries, listOf(track("a"), track("b"), track("c"), track("d")))
        assertThat(extra.mismatch).isEqualTo(QueueProjectionMismatch(3, ProjectionDrift.MANAGER_HAS_MORE, null, "d"))
        assertThat(QueueProjection.classification(extra.mismatch!!)).isEqualTo("MANAGER_EXTRA_OCCURRENCE")
        assertThat(model.snapshot()).isEqualTo(before)
    }

    @Test
    fun `duplicate occurrences project as repeated ids and count matters`() {
        val model = QueueOccurrenceModel.create(lease)
        model.insertManual(track("x", "first"))
        model.insertManual(track("x", "second"))
        val entries = model.entries()

        assertThat(QueueProjection.compare(entries, listOf(track("x"), track("x"))).matches).isTrue()
        val dropped = QueueProjection.compare(entries, listOf(track("x")))
        assertThat(dropped.mismatch).isEqualTo(QueueProjectionMismatch(1, ProjectionDrift.MODEL_HAS_MORE, "x", null))
    }
}
