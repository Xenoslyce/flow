package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Astra 2026-12-17, finding 1/2: a discovery computed from a brain snapshot must not be
 * returned or merged once the brain was reset/imported or a project archived/promoted
 * while generation was running. The test hook stands in for that interleaving.
 */
class NeuroStaleDiscoveryTest {
    private fun engine(brain: UserBrain = UserBrain(idfTotalDocuments = 10)): FlowNeuroEngine {
        val storage: NeuroStorage =
            mockk(relaxed = true) {
                coEvery { load() } returns brain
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
    fun `reset during generation discards the stale discovery result`() =
        runBlocking {
            val engine = engine()
            engine.beforeDiscoveryMergeHook = { engine.resetBrain() }
            val queries = engine.generateDiscoveryQueries()
            val brain = engine.getBrainSnapshot()
            engine.shutdown()
            assertThat(queries).isEmpty()
            // Nothing from the old snapshot was learned into the reset brain.
            assertThat(brain.recentQueryTokens).isEmpty()
            assertThat(brain.clusterRotation).isEmpty()
        }

    @Test
    fun `archive during project generation discards stale result and leaves archived brain clean`() =
        runBlocking {
            val engine = engine()
            engine.startProject()
            engine.beforeDiscoveryMergeHook = { engine.archiveProject() }
            val queries = engine.generateDiscoveryQueries()
            val brain = engine.getBrainSnapshot()
            engine.shutdown()
            assertThat(queries).isEmpty()
            assertThat(brain.recentQueryTokens).isEmpty()
            assertThat(brain.clusterRotation).isEmpty()
        }

    @Test
    fun `normal generation still returns queries and records rotation`() =
        runBlocking {
            val learnedBrain =
                UserBrain(
                    totalInteractions = 120,
                    idfTotalDocuments = 30,
                    preferredTopics = setOf("Physics", "Chess", "Guitar"),
                    globalVector = ContentVector(topics = mapOf("physics" to 0.7, "chess" to 0.55, "guitar" to 0.4)),
                )
            val engine = engine(learnedBrain)
            val queries = engine.generateDiscoveryQueries()
            val brain = engine.getBrainSnapshot()
            engine.shutdown()
            assertThat(queries).isNotEmpty()
            assertThat(brain.recentQueryTokens).isNotEmpty()
        }
}
