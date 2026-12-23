package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

/** A tag pass that threw once gets another go when the library is shown again, with no refresh needed. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalLibraryTagRetryTest {
    private class OnceFailingTags : LocalMediaSource {
        var reads = 0
        var tagPasses = 0

        override suspend fun read(): LocalLibrary {
            reads++
            return LocalLibrary(videos = listOf(item()))
        }

        override suspend fun complete(read: LocalLibrary): LocalLibrary {
            tagPasses++
            if (tagPasses == 1) throw IOException("file busy")
            return read.copy(videos = read.videos.map { it.copy(title = "Tagged") })
        }

        override fun generation(): Long = 7L

        override fun changes(): Flow<Unit> = emptyFlow()
    }

    private fun TestScope.loader(source: LocalMediaSource): LocalLibraryLoader {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        backgroundScope.coroutineContext.job.invokeOnCompletion { scope.cancel() }
        return LocalLibraryLoader(source, scope, changeDebounceMs = 0L, stopTimeoutMs = 0L)
    }

    @Test
    fun `reopening the library finishes the tags without reading the files again`() =
        runTest {
            val source = OnceFailingTags()
            val loader = loader(source)
            val first = mutableListOf<LocalLibrary>()
            launch { loader.library.collect { first += it } }.also { advanceUntilIdle() }.cancel()
            advanceUntilIdle()
            assertThat(
                first
                    .last()
                    .videos
                    .single()
                    .title,
            ).isEqualTo("Clip")

            val again = mutableListOf<LocalLibrary>()
            val watcher = launch { loader.library.collect { again += it } }
            advanceUntilIdle()
            watcher.cancel()

            assertThat(source.reads).isEqualTo(1)
            assertThat(source.tagPasses).isEqualTo(2)
            assertThat(
                again
                    .last()
                    .videos
                    .single()
                    .title,
            ).isEqualTo("Tagged")
        }

    private companion object {
        fun item() =
            LocalMediaItem(
                id = 1,
                isVideo = true,
                contentUri = "content://media/external/video/media/1",
                title = "Clip",
                durationMs = 1_000,
                sizeBytes = 1,
                dateAddedMs = 1,
            )
    }
}
