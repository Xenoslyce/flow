package io.github.aedev.flow.player.queue

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Shadow-mode queue wiring (ULTRA-024 Q1): mirror manager edits and report projection drift. */
class QueueShadowTrackerTest {
    private fun track(
        id: String,
        title: String = id,
    ) = MusicTrack(videoId = id, title = title, artist = "Artist", thumbnailUrl = "", duration = 180)

    private val a = track("a")
    private val b = track("b")
    private val c = track("c")
    private val d = track("d")
    private val e = track("e")

    @Test
    fun `mirrors append insert remove restore move replace and shuffle without drift`() {
        val drifts = mutableListOf<QueueShadowDrift>()
        val tracker = QueueShadowTracker { drifts += it }
        tracker.replaceAll(listOf(a, b, c), "playTrack")

        tracker.append(d, listOf(a, b, c, d), "addToQueue")
        tracker.insert(1, e, listOf(a, e, b, c, d), "insertMediaItem")
        tracker.insert(0, track("head"), listOf(track("head"), a, e, b, c, d), "insertHead")
        tracker.remove(2, listOf(track("head"), a, b, c, d), "removeFromQueue")
        tracker.move(0, 4, listOf(a, b, c, d, track("head")), "moveMediaItem")
        tracker.insert(3, track("restored"), listOf(a, b, c, track("restored"), d, track("head")), "restoreToQueue")
        tracker.shuffled(listOf(track("head"), d, a, track("restored"), b, c), "shuffleQueue")
        tracker.replaceTrack(
            0,
            track("head", "renamed"),
            listOf(track("head", "renamed"), d, a, track("restored"), b, c),
            "replaceQueueTrack",
        )

        assertThat(drifts).isEmpty()
        assertThat(tracker.driftCount).isEqualTo(0)
        assertThat(tracker.drifts).isEmpty()
    }

    @Test
    fun `reports lost and extra manager entries then resyncs so later operations stay quiet`() {
        val tracker = QueueShadowTracker()
        tracker.replaceAll(listOf(a, b, c), "playTrack")

        // Manager lost c while the model appended d: model [a,b,c,d] vs manager [a,b,c].
        tracker.append(d, listOf(a, b, c), "addToQueue")
        assertThat(tracker.driftCount).isEqualTo(1)
        val lost = tracker.drifts.single()
        assertThat(lost.operation).isEqualTo("addToQueue")
        assertThat(lost.mismatch?.drift).isEqualTo(ProjectionDrift.MODEL_HAS_MORE)
        assertThat(lost.mismatch?.index).isEqualTo(3)
        assertThat(lost.classification).isEqualTo("MANAGER_LOST_OCCURRENCE")

        // Resynced to [a,b,c]: appending e matches and records no new drift.
        tracker.append(e, listOf(a, b, c, e), "addToQueue")
        assertThat(tracker.driftCount).isEqualTo(1)

        // Manager gained an untracked entry: model [a,b,c,e] vs manager [a,b,c,e,f].
        tracker.append(track("f"), listOf(a, b, c, e, track("f"), track("g")), "addToQueue")
        assertThat(tracker.driftCount).isEqualTo(2)
        val extra = tracker.drifts.last()
        assertThat(extra.mismatch?.drift).isEqualTo(ProjectionDrift.MANAGER_HAS_MORE)
        assertThat(extra.classification).isEqualTo("MANAGER_EXTRA_OCCURRENCE")
    }

    @Test
    fun `reports reorder drift and duplicate-aware shuffle drift`() {
        val tracker = QueueShadowTracker()
        tracker.replaceAll(listOf(a, b, c), "playTrack")

        // Manager reordered b and c without the model seeing it.
        tracker.remove(0, listOf(a, c, b), "removeFromQueue")
        assertThat(tracker.driftCount).isEqualTo(1)
        val reordered = tracker.drifts.single()
        assertThat(reordered.mismatch?.drift).isEqualTo(ProjectionDrift.VIDEO_ID)
        assertThat(reordered.classification).isEqualTo("ORDER_OR_TRACK_DRIFT")

        // Resynced to [a,c,b]: a shuffle preserving those entries matches.
        tracker.shuffled(listOf(b, a, c), "shuffleQueue")
        assertThat(tracker.driftCount).isEqualTo(1)

        // A shuffle that drops or duplicates an entry is caught.
        tracker.shuffled(listOf(b, b, a), "shuffleQueue")
        assertThat(tracker.driftCount).isEqualTo(2)
        assertThat(tracker.drifts.last().detail).contains("introduced b")
    }

    @Test
    fun `shuffle detects size drift`() {
        val tracker = QueueShadowTracker()
        tracker.replaceAll(listOf(a, b, c), "playTrack")

        tracker.shuffled(listOf(b, c), "shuffleQueue")

        assertThat(tracker.driftCount).isEqualTo(1)
        assertThat(
            tracker.drifts
                .single()
                .mismatch
                ?.drift,
        ).isEqualTo(ProjectionDrift.VIDEO_ID)
    }

    @Test
    fun `internal failures and blank ids are recorded instead of thrown`() {
        val tracker = QueueShadowTracker()
        val blank = track("")

        tracker.replaceAll(listOf(blank), "playTrack")
        assertThat(tracker.driftCount).isEqualTo(1)
        assertThat(
            tracker.drifts
                .single()
                .mismatch
                ?.drift,
        ).isEqualTo(ProjectionDrift.MANAGER_HAS_MORE)

        tracker.append(blank, listOf(blank), "addToQueue")
        assertThat(tracker.driftCount).isEqualTo(2)
        assertThat(tracker.drifts.last().detail).contains("videoId")
    }

    @Test
    fun `clear resets the baseline`() {
        val tracker = QueueShadowTracker()
        tracker.replaceAll(listOf(a, b), "playTrack")
        tracker.clear("resetQueueState")
        tracker.replaceAll(listOf(c), "playTrack")

        assertThat(tracker.drifts).isEmpty()
    }
}
