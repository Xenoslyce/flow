package io.github.aedev.flow.data.recommendation

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * ULTRA-058 (V08/V09): intervals merge once, and only verified spans may mark target
 * minutes as watched. The headline case is blueprint Ch04: a 25-minute edit of a stream
 * where 12 minutes were watched, 8 are unseen source, and 5 are new commentary.
 */
class WatchIntervalsTest {
    private fun interval(
        startMin: Int,
        endMin: Int,
    ) = WatchInterval(startMin * 60_000L, endMin * 60_000L)

    @Test
    fun `merge coalesces overlaps and touching intervals`() {
        val merged =
            IntervalSets.merge(
                listOf(interval(10, 20), interval(0, 5), interval(5, 12), interval(30, 31)),
            )
        assertThat(merged).containsExactly(interval(0, 20), interval(30, 31)).inOrder()
    }

    @Test
    fun `complement and subtract stay exact`() {
        val covered = listOf(interval(0, 12), interval(20, 25))
        assertThat(IntervalSets.complement(25 * 60_000L, covered))
            .containsExactly(interval(12, 20))
            .inOrder()
        assertThat(IntervalSets.subtract(listOf(interval(0, 25)), covered))
            .containsExactly(interval(12, 20))
            .inOrder()
    }

    @Test
    fun `blueprint example offers thirteen unseen minutes`() {
        // Source stream 20 min; edit = first 20 min (12 watched, 8 unseen) + 5 min new
        // commentary inserted at the end, fully verified.
        val spans =
            listOf(
                SpanMapping(0, 20 * 60_000L, 0, 20 * 60_000L, SpanBasis.VERIFIED),
                SpanMapping(20 * 60_000L, 20 * 60_000L, 20 * 60_000L, 25 * 60_000L, SpanBasis.VERIFIED),
            )
        val result =
            SpanMaps.remaining(
                targetDurationMs = 25 * 60_000L,
                targetAudioEdition = null,
                watchedSource = listOf(interval(0, 12)),
                spans = spans,
            )
        assertThat(result.coverageComplete).isTrue()
        assertThat(result.eligible).containsExactly(interval(12, 25)).inOrder()
        assertThat(result.eligibleMs).isEqualTo(13 * 60_000L)
    }

    @Test
    fun `partial mapping keeps uncovered minutes uncertain`() {
        val spans = listOf(SpanMapping(0, 20 * 60_000L, 0, 20 * 60_000L, SpanBasis.VERIFIED))
        val result =
            SpanMaps.remaining(
                targetDurationMs = 25 * 60_000L,
                targetAudioEdition = null,
                watchedSource = listOf(interval(0, 12)),
                spans = spans,
            )
        assertThat(result.coverageComplete).isFalse()
        assertThat(result.eligible).containsExactly(interval(12, 20)).inOrder()
        assertThat(result.uncertain).containsExactly(interval(20, 25)).inOrder()
    }

    @Test
    fun `inferred spans never mark minutes watched`() {
        val spans = listOf(SpanMapping(0, 25 * 60_000L, 0, 25 * 60_000L, SpanBasis.INFERRED))
        val result =
            SpanMaps.remaining(
                targetDurationMs = 25 * 60_000L,
                targetAudioEdition = null,
                watchedSource = listOf(interval(0, 12)),
                spans = spans,
            )
        assertThat(result.eligible).isEmpty()
        assertThat(result.uncertain).containsExactly(interval(0, 25)).inOrder()
    }

    @Test
    fun `audio edition mismatch does not count watched footage`() {
        // New commentary overlays familiar footage with a different audio edition (V09):
        // the span is verified but for the dub, the target is the sub.
        val spans =
            listOf(
                SpanMapping(0, 25 * 60_000L, 0, 25 * 60_000L, SpanBasis.VERIFIED, audioEdition = "dub"),
            )
        val result =
            SpanMaps.remaining(
                targetDurationMs = 25 * 60_000L,
                targetAudioEdition = "sub",
                watchedSource = listOf(interval(0, 25)),
                spans = spans,
            )
        assertThat(result.eligible).isEmpty()
        assertThat(result.uncertain).containsExactly(interval(0, 25)).inOrder()
    }

    @Test
    fun `store merges recordings per edition`() =
        runBlocking {
            val store = WatchIntervalStore(mockk<Context>(relaxed = true))
            store.record("ed1", interval(0, 12))
            store.record("ed1", interval(10, 15))
            store.record("ed2", interval(0, 3))
            assertThat(store.intervals("ed1")).containsExactly(interval(0, 15)).inOrder()
            assertThat(store.intervals("ed2")).containsExactly(interval(0, 3)).inOrder()
            store.clear("ed1")
            assertThat(store.intervals("ed1")).isEmpty()
        }
}
