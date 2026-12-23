package io.github.aedev.flow.data.audio.eq

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** A drag let go where it began, or a restored backup, ends the preview: the players hear the saved curve. */
@OptIn(ExperimentalCoroutinesApi::class)
class EqualizerPreviewEndsTest {
    private class Persistence : EqStatePersistence {
        override suspend fun load(): EqState = EqState()

        override suspend fun save(state: EqState) = Unit
    }

    private fun TestScope.repository(): EqualizerRepository {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return EqualizerRepository(Persistence(), CoroutineScope(SupervisorJob() + dispatcher), dispatcher)
    }

    @Test
    fun `an edit that changes nothing still ends the preview`() =
        runTest {
            val repository = repository()
            advanceUntilIdle()
            repository.preview(EqCurve(bands = listOf(EqBand(1_000.0, 6.0))))
            runCurrent()

            repository.update { it }
            runCurrent()

            assertThat(repository.processingSpec.value.bands).isEmpty()
        }

    @Test
    fun `a restored backup ends the preview`() =
        runTest {
            val repository = repository()
            advanceUntilIdle()
            repository.preview(EqCurve(bands = listOf(EqBand(1_000.0, 6.0))))
            runCurrent()

            repository.importJson(EqStateJson.encode(EqState()))
            runCurrent()

            assertThat(repository.processingSpec.value.bands).isEmpty()
        }
}
