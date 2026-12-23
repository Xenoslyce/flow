package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

/** ULTRA-028: a read that fails after a good one reports the failure but keeps the good read's files. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalLibraryKeepsGoodReadTest {
    private class FlakySource : LocalMediaSource {
        var failNext = false
        var reads = 0

        override suspend fun read(): LocalLibrary {
            reads++
            if (failNext) {
                failNext = false
                throw IOException("MediaStore returned no cursor")
            }
            return LocalLibrary(videos = listOf(item(reads.toLong())))
        }

        override fun generation(): Long? = null

        override fun changes(): Flow<Unit> = emptyFlow()
    }

    private fun TestScope.loader(source: LocalMediaSource): LocalLibraryLoader {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        backgroundScope.coroutineContext.job.invokeOnCompletion { scope.cancel() }
        return LocalLibraryLoader(source, scope, changeDebounceMs = 0L, stopTimeoutMs = 0L)
    }

    @Test
    fun `a failed refresh after a good read keeps the good files and reports the failure`() =
        runTest {
            val source = FlakySource()
            val loader = loader(source)
            val seen = mutableListOf<LocalLibrary>()
            val watcher = launch { loader.library.collect { seen += it } }
            advanceUntilIdle()
            assertThat(seen.last().failed).isFalse()

            source.failNext = true
            loader.refresh()
            advanceUntilIdle()
            watcher.cancel()

            assertThat(source.reads).isEqualTo(2)
            assertThat(seen.last().failed).isTrue()
            assertThat(seen.last().videos.map { it.id }).containsExactly(1L)
        }

    @Test
    fun `a first read that fails still reports the failure`() =
        runTest {
            val source = FlakySource().apply { failNext = true }
            val loader = loader(source)

            assertThat(loader.library.first().failed).isTrue()
        }

    private companion object {
        fun item(id: Long) =
            LocalMediaItem(
                id = id,
                isVideo = true,
                contentUri = "content://media/external/video/media/$id",
                title = "Clip $id",
                durationMs = 1_000,
                sizeBytes = 1,
                dateAddedMs = id,
            )
    }
}
