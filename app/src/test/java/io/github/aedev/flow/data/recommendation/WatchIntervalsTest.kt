package io.github.aedev.flow.data.recommendation

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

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

    private fun tempDatastore(): Pair<File, DataStore<WatchIntervalStore.WatchIndex>> {
        val file = Files.createTempFile("watch-intervals", ".json").toFile()
        val store: DataStore<WatchIntervalStore.WatchIndex> =
            DataStoreFactory.create(
                serializer = WatchIntervalStore.WatchSerializer,
                produceFile = { file },
            )
        return file to store
    }

    private fun storeWith(ds: DataStore<WatchIntervalStore.WatchIndex>) = WatchIntervalStore(mockk<Context>(relaxed = true), ds)

    @Test
    fun `store merges recordings and persists round trip`() =
        runBlocking {
            val (file, ds) = tempDatastore()
            try {
                val store = storeWith(ds)
                assertThat(store.record("ed1", interval(0, 12))).isTrue()
                assertThat(store.record("ed1", interval(10, 15))).isTrue()
                assertThat(store.record("ed2", interval(0, 3))).isTrue()
                assertThat(store.intervals("ed1")).containsExactly(interval(0, 15)).inOrder()

                val reloaded =
                    WatchIntervalStore(mockk<Context>(relaxed = true), ds).also { it.load() }
                assertThat(reloaded.intervals("ed1")).containsExactly(interval(0, 15)).inOrder()
                assertThat(reloaded.intervals("ed2")).containsExactly(interval(0, 3)).inOrder()
            } finally {
                file.delete()
            }
        }

    @Test
    fun `store reports persistence failure and rolls back`() =
        runBlocking {
            val broken =
                mockk<DataStore<WatchIntervalStore.WatchIndex>> {
                    coEvery { updateData(any()) } throws IOException("disk full")
                }
            val store = storeWith(broken)
            assertThat(store.record("ed1", interval(0, 5))).isFalse()
            assertThat(store.intervals("ed1")).isEmpty()
            assertThat(store.record("", interval(0, 5))).isFalse()
        }

    @Test
    fun `cancellation during persist rolls back memory and rethrows`() =
        runBlocking {
            val canceled =
                mockk<DataStore<WatchIntervalStore.WatchIndex>> {
                    coEvery { updateData(any()) } throws CancellationException("cancelled")
                }
            val store = storeWith(canceled)
            var thrown = false
            try {
                store.record("ed", interval(0, 5))
            } catch (e: CancellationException) {
                thrown = true
            }
            assertThat(thrown).isTrue()
            assertThat(store.intervals("ed")).isEmpty()
        }

    @Test
    fun `store rolls back to seeded state on failed write`() =
        runBlocking {
            var fail = false
            val ds =
                mockk<DataStore<WatchIntervalStore.WatchIndex>> {
                    coEvery { updateData(any()) } answers {
                        if (fail) throw IOException("disk full")
                        WatchIntervalStore.WatchIndex()
                    }
                }
            val store = storeWith(ds)
            assertThat(store.record("ed", interval(0, 5))).isTrue()
            fail = true
            assertThat(store.record("ed", interval(10, 15))).isFalse()
            assertThat(store.intervals("ed")).containsExactly(interval(0, 5)).inOrder()
        }

    @Test
    fun `store serializes concurrent records`() =
        runBlocking {
            val (file, ds) = tempDatastore()
            try {
                val store = storeWith(ds)
                val results =
                    (0 until 20)
                        .map { i ->
                            async(Dispatchers.Default) { store.record("ed", interval(i * 2, i * 2 + 1)) }
                        }.awaitAll()
                assertThat(results).containsExactlyElementsIn(List(20) { true })
                assertThat(store.intervals("ed")).hasSize(20)
            } finally {
                file.delete()
            }
        }

    @Test
    fun `audio-agnostic span never hides named target`() {
        val spans = listOf(SpanMapping(0, 25 * 60_000L, 0, 25 * 60_000L, SpanBasis.VERIFIED, audioEdition = null))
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
    fun `out-of-range spans are clipped and zero target is empty`() {
        val spans =
            listOf(
                SpanMapping(0, 30 * 60_000L, 0, 30 * 60_000L, SpanBasis.VERIFIED),
            )
        val clipped =
            SpanMaps.remaining(
                targetDurationMs = 25 * 60_000L,
                targetAudioEdition = null,
                watchedSource = listOf(interval(0, 12)),
                spans = spans,
            )
        assertThat(clipped.eligible).containsExactly(interval(12, 25)).inOrder()
        assertThat(clipped.uncertain).isEmpty()
        val zero =
            SpanMaps.remaining(
                targetDurationMs = 0L,
                targetAudioEdition = null,
                watchedSource = listOf(interval(0, 12)),
                spans = spans,
            )
        assertThat(zero.eligible).isEmpty()
        assertThat(zero.uncertain).isEmpty()
    }

    @Test
    fun `mid-target insertion maps offsets without hiding new material`() {
        // src 0-8 -> dst 0-8, 5-min commentary insertion dst 8-13, src 8-20 -> dst 13-25
        val spans =
            listOf(
                SpanMapping(0, 8 * 60_000L, 0, 8 * 60_000L, SpanBasis.VERIFIED),
                SpanMapping(8 * 60_000L, 8 * 60_000L, 8 * 60_000L, 13 * 60_000L, SpanBasis.VERIFIED),
                SpanMapping(8 * 60_000L, 20 * 60_000L, 13 * 60_000L, 25 * 60_000L, SpanBasis.VERIFIED),
            )
        val result =
            SpanMaps.remaining(
                targetDurationMs = 25 * 60_000L,
                targetAudioEdition = null,
                watchedSource = listOf(interval(0, 12)),
                spans = spans,
            )
        assertThat(result.coverageComplete).isTrue()
        assertThat(result.eligible).containsExactly(interval(8, 13), interval(17, 25)).inOrder()
    }

    @Test
    fun `resetBrain clears watched intervals`() =
        runBlocking {
            val (file, ds) = tempDatastore()
            try {
                val intervalStore = storeWith(ds)
                val storage: NeuroStorage =
                    mockk(relaxed = true) {
                        coEvery { load() } returns UserBrain()
                        coEvery { save(any()) } returns Unit
                    }
                val contentStore =
                    mockk<NeuroContentStore>(relaxed = true) { every { topicsFor(any()) } returns null }
                val engine =
                    FlowNeuroEngine(
                        mockk(relaxed = true),
                        storage,
                        contentStore,
                        mockk(relaxed = true),
                        mockk(relaxed = true),
                        mockk(relaxed = true),
                        intervalStore,
                        learningPaused = { false },
                    )
                assertThat(engine.recordWatchedInterval("ed1", 0L, 5 * 60_000L)).isTrue()
                assertThat(intervalStore.intervals("ed1")).hasSize(1)
                engine.resetBrain()
                assertThat(intervalStore.intervals("ed1")).isEmpty()
                engine.shutdown()
            } finally {
                file.delete()
            }
        }
}
