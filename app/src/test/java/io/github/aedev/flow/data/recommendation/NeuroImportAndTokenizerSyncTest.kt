package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * ULTRA-063: seed clustering must stem with the engine tokenizer (language profile included),
 * and an imported brain must not inherit the previous session's caches.
 */
class NeuroImportAndTokenizerSyncTest {
    @Test
    fun `cluster key uses the shared tokenizer`() {
        val tokenizer =
            mockk<NeuroTokenizer> {
                every { tokenize(any()) } returns listOf("hola")
                every { keyOf(any()) } answers { if (firstArg<String>() == "hola") "hola-key" else "zzz" }
            }
        val seed =
            GraphSeedInput(
                id = "x",
                title = "hola mundo",
                channelId = "c",
                source = GraphSeedSource.WATCH_HISTORY,
                engagementWeight = 1.0,
                timestamp = 0L,
                durationSec = 600,
                percentWatched = 1.0,
            )
        val previous = GraphSeedSelector.useTokenizer(tokenizer)
        try {
            assertThat(GraphSeedSelector.clusterKey(seed)).isEqualTo("hola-key")
        } finally {
            // Restore the previously shared tokenizer (or clear back to fallback by
            // installing a fresh default only when nothing was shared before).
            GraphSeedSelector.useTokenizer(previous ?: NeuroTokenizer())
        }
    }

    @Test
    fun `import replaces the brain and resets the session`() =
        runBlocking {
            val imported = UserBrain(totalInteractions = 7)
            val storage: NeuroStorage =
                mockk(relaxed = true) {
                    coEvery { load() } returns UserBrain()
                    coEvery { importFromStream(any()) } returns imported
                }
            val contentStore: NeuroContentStore = mockk(relaxed = true) { every { topicsFor(any()) } returns null }
            val engine = FlowNeuroEngine(mockk(relaxed = true), storage, contentStore, learningPaused = { false })

            engine.recordFeedImpressions(listOf("before-import"))
            assertThat(engine.importBrainFromStream(ByteArrayInputStream(ByteArray(0)))).isTrue()

            assertThat(engine.getBrainSnapshot().totalInteractions).isEqualTo(7)
            assertThat(engine.getBrainSnapshot().feedHistory).isEmpty()
            assertThat(engine.getSessionDurationMinutes()).isEqualTo(0L)
            engine.shutdown()
        }
}
