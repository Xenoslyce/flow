package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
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

/** A good read's finished tags still reach the screen when a failed read is carrying its files. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalLibraryCarriedCompletionTest {
    private class SlowTagsSource : LocalMediaSource {
        val tagsDone = CompletableDeferred<Unit>()
        var failNext = false

        override suspend fun read(): LocalLibrary {
            if (failNext) throw IOException("MediaStore returned no cursor")
            return LocalLibrary(videos = listOf(item(1L, "Untagged")))
        }

        override suspend fun complete(read: LocalLibrary): LocalLibrary {
            tagsDone.await()
            return read.copy(videos = read.videos.map { it.copy(title = "Tagged") })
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
    fun `tags that finish after a failed refresh are shown, still marked failed`() =
        runTest {
            val source = SlowTagsSource()
            val loader = loader(source)
            val seen = mutableListOf<LocalLibrary>()
            val watcher = launch { loader.library.collect { seen += it } }
            advanceUntilIdle()
            assertThat(
                seen
                    .last()
                    .videos
                    .single()
                    .title,
            ).isEqualTo("Untagged")

            source.failNext = true
            loader.refresh()
            advanceUntilIdle()
            assertThat(seen.last().failed).isTrue()

            source.tagsDone.complete(Unit)
            advanceUntilIdle()
            watcher.cancel()

            assertThat(
                seen
                    .last()
                    .videos
                    .single()
                    .title,
            ).isEqualTo("Tagged")
            assertThat(seen.last().failed).isTrue()
        }

    private companion object {
        fun item(
            id: Long,
            title: String,
        ) = LocalMediaItem(
            id = id,
            isVideo = true,
            contentUri = "content://media/external/video/media/$id",
            title = title,
            durationMs = 1_000,
            sizeBytes = 1,
            dateAddedMs = id,
        )
    }
}
