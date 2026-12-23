package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * ULTRA-027: a refresh that reads the same files as the read on screen still publishes its finished
 * tags, though the StateFlow kept the earlier, equal object.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalLibraryEqualReadTest {
    private class SameFilesSource : LocalMediaSource {
        val changeSignal = MutableSharedFlow<Unit>()
        var completeGate = CompletableDeferred<Unit>()

        override suspend fun read(): LocalLibrary = LocalLibrary(videos = listOf(item(1)))

        override fun generation(): Long? = null

        override fun changes(): Flow<Unit> = changeSignal

        override suspend fun complete(read: LocalLibrary): LocalLibrary {
            completeGate.await()
            return read.copy(videos = read.videos.map { it.copy(title = "${it.title} from its file") })
        }
    }

    private fun TestScope.loader(source: LocalMediaSource): LocalLibraryLoader {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        backgroundScope.coroutineContext.job.invokeOnCompletion { scope.cancel() }
        return LocalLibraryLoader(source, scope, changeDebounceMs = 0L, stopTimeoutMs = 0L)
    }

    @Test
    fun `an equal re-read still gets its finished tags on screen`() =
        runTest {
            val source = SameFilesSource()
            val loader = loader(source)
            val seen = mutableListOf<LocalLibrary>()
            val watcher = launch { loader.library.collect { seen += it } }
            advanceUntilIdle()

            // A change arrives while the first read is still being finished; the re-read is equal.
            source.changeSignal.emit(Unit)
            advanceUntilIdle()
            source.completeGate.complete(Unit)
            advanceUntilIdle()
            watcher.cancel()

            assertThat(
                seen
                    .last()
                    .videos
                    .single()
                    .title,
            ).isEqualTo("Clip 1 from its file")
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
