package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Jan 2, the memory climb in bulk downloads: twenty finished files mean a few reads of the device, not twenty. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalLibraryReloadGapTest {
    private class CountingSource : LocalMediaSource {
        var reads = 0
        val changeSignal = MutableSharedFlow<Unit>()

        override suspend fun read(): LocalLibrary {
            reads++
            return LocalLibrary()
        }

        override fun generation(): Long? = null

        override fun changes(): Flow<Unit> = changeSignal
    }

    @Test
    fun `files finished two seconds apart are read together, and the last one still lands`() =
        runTest {
            val source = CountingSource()
            val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            backgroundScope.coroutineContext.job.invokeOnCompletion { scope.cancel() }
            val loader = LocalLibraryLoader(source, scope, changeDebounceMs = 750L, stopTimeoutMs = 0L, minReloadGapMs = 10_000L)
            val watcher = launch { loader.library.collect {} }
            runCurrent()
            val opening = source.reads

            repeat(20) {
                source.changeSignal.emit(Unit)
                advanceTimeBy(2_000L)
            }
            advanceUntilIdle()

            // 40 seconds of reports: a read about every ten seconds and one after the last, never one per file.
            assertThat(source.reads - opening).isAtMost(6)
            assertThat(source.reads - opening).isAtLeast(2)
            watcher.cancel()
        }
}
