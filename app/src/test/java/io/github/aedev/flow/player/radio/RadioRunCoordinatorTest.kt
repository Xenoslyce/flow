package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * ULTRA-024 §2: run tokens, generation fencing and derived loading for the radio coordinator.
 * These are the production decisions used by MusicRadioSession, exercised on plain JVM.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RadioRunCoordinatorTest {
    @Test
    fun `stale run finishing late cannot clear a newer run's loading`() =
        runTest {
            val loading = mutableListOf<Boolean>()
            val runs = RadioRunCoordinator(backgroundScope) { loading += it }
            val gateA = CompletableDeferred<Unit>()
            val a = runs.launch(RadioRunKind.START) { gateA.await() }
            runCurrent()
            assertThat(loading).containsExactly(true)

            runs.invalidate()
            val gateB = CompletableDeferred<Unit>()
            val b =
                runs.launch(
                    RadioRunKind.TUNE,
                    cancelKinds = setOf(RadioRunKind.TUNE, RadioRunKind.REFILL),
                ) { gateB.await() }
            runCurrent()

            assertThat(loading).containsExactly(true, false, true).inOrder()
            runs.finish(a)
            assertThat(loading.last()).isTrue()
            assertThat(runs.isCurrent(a)).isFalse()
            assertThat(runs.isCurrent(b)).isTrue()

            gateB.complete(Unit)
            runCurrent()
            assertThat(loading.last()).isFalse()
        }

    @Test
    fun `cancelling a kind revokes only its tokens and keeps other loading alive`() =
        runTest {
            val loading = mutableListOf<Boolean>()
            val runs = RadioRunCoordinator(backgroundScope) { loading += it }
            val startGate = CompletableDeferred<Unit>()
            val refillGate = CompletableDeferred<Unit>()
            val start = runs.launch(RadioRunKind.START) { startGate.await() }
            val refill = runs.launch(RadioRunKind.REFILL) { refillGate.await() }

            runs.cancel(setOf(RadioRunKind.REFILL))
            runCurrent()

            assertThat(runs.isActive(RadioRunKind.REFILL)).isFalse()
            assertThat(runs.isCurrent(refill)).isFalse()
            assertThat(runs.isCurrent(start)).isTrue()
            assertThat(loading.last()).isTrue()

            runs.finish(start)
            assertThat(loading.last()).isFalse()
        }

    @Test
    fun `relaunching a kind cancels the old job and does not flicker loading`() =
        runTest {
            val loading = mutableListOf<Boolean>()
            val runs = RadioRunCoordinator(backgroundScope) { loading += it }
            val gate1 = CompletableDeferred<Unit>()
            val gate2 = CompletableDeferred<Unit>()
            val first = runs.launch(RadioRunKind.REFILL) { gate1.await() }
            runCurrent()
            val second =
                runs.launch(
                    RadioRunKind.REFILL,
                    cancelKinds = setOf(RadioRunKind.REFILL),
                ) { gate2.await() }
            runCurrent()

            assertThat(runs.isCurrent(first)).isFalse()
            assertThat(runs.isCurrent(second)).isTrue()
            assertThat(loading).containsExactly(true)

            gate2.complete(Unit)
            runCurrent()
            assertThat(loading).containsExactly(true, false).inOrder()
        }

    @Test
    fun `cancelled run always finishes its token and clears loading`() =
        runTest {
            val loading = mutableListOf<Boolean>()
            val runs = RadioRunCoordinator(backgroundScope) { loading += it }
            runs.launch(RadioRunKind.TUNE) { awaitCancellation() }
            runCurrent()

            runs.cancel(setOf(RadioRunKind.TUNE))
            advanceUntilIdle()

            assertThat(loading).containsExactly(true, false).inOrder()
        }

    @Test
    fun `invalidate fences stale generations and station lookup does not own loading`() =
        runTest {
            val loading = mutableListOf<Boolean>()
            val runs = RadioRunCoordinator(backgroundScope) { loading += it }
            val g0 = runs.generation()
            val lookup = runs.launch(RadioRunKind.STATION_CLAIM, loading = false) { awaitCancellation() }
            runCurrent()
            assertThat(loading).isEmpty()

            val g1 = runs.invalidate()

            assertThat(g1).isGreaterThan(g0)
            assertThat(runs.generation()).isEqualTo(g1)
            assertThat(runs.isCurrent(lookup)).isFalse()
            assertThat(loading).isEmpty()
        }
}
