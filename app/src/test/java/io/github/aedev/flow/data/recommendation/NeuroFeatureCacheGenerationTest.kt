package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Astra 2026-12-17 #63: a clear during an out-of-lock extraction must prevent the
 * obsolete vector from being inserted back into the feature cache.
 */
class NeuroFeatureCacheGenerationTest {
    private fun engine(): FlowNeuroEngine {
        val storage: NeuroStorage =
            mockk(relaxed = true) {
                coEvery { load() } returns UserBrain(idfTotalDocuments = 5, languageProfile = "en")
                coEvery { save(any()) } returns Unit
            }
        val contentStore =
            mockk<NeuroContentStore>(relaxed = true) { every { topicsFor(any()) } returns null }
        return FlowNeuroEngine(
            mockk(relaxed = true),
            storage,
            contentStore,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            learningPaused = { false },
        )
    }

    @Test
    fun `cache invalidated during extraction is not repopulated with the stale vector`() =
        runBlocking {
            val engine = engine()
            val video =
                Video(
                    id = "race-video",
                    title = "Quantum gravity explained simply",
                    channelName = "Physics Lab",
                    channelId = "ch-physics",
                    thumbnailUrl = "",
                    duration = 600,
                    viewCount = 1_000L,
                    uploadDate = "",
                )
            var hookCalls = 0
            engine.beforeFeatureCacheInsertHook = {
                hookCalls++
                engine.invalidateFeatureCache()
            }
            engine.topTopicsFor(video, 5)
            assertThat(hookCalls).isEqualTo(1)

            // Second call must re-extract (the first insert was refused) and now caches normally.
            engine.beforeFeatureCacheInsertHook = { hookCalls++ }
            engine.topTopicsFor(video, 5)
            assertThat(hookCalls).isEqualTo(2)

            // Third call hits the cache: no extraction/insertion hook.
            engine.topTopicsFor(video, 5)
            assertThat(hookCalls).isEqualTo(2)
            engine.shutdown()
        }
}
