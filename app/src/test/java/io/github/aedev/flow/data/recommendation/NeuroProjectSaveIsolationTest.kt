package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * ULTRA-053 activation blocker: debounced saves must not persist provisional
 * learning while a temporary project is active. Only archive/promote save.
 */
class NeuroProjectSaveIsolationTest {
    private fun video(
        id: String,
        title: String,
    ) = Video(
        id = id,
        title = title,
        channelName = "Physics Lab",
        channelId = "ch-physics",
        thumbnailUrl = "",
        duration = 900,
        viewCount = 1L,
        uploadDate = "",
    )

    private fun recordingEngine(saved: MutableList<UserBrain>): FlowNeuroEngine {
        val storage: NeuroStorage =
            mockk(relaxed = true) {
                coEvery { load() } returns UserBrain()
                coEvery { save(any()) } answers {
                    saved += firstArg<UserBrain>()
                    Unit
                }
            }
        val content: NeuroContentStore =
            mockk(relaxed = true) {
                every { topicsFor(any()) } returns null
            }
        return FlowNeuroEngine(
            mockk(relaxed = true),
            storage,
            content,
            mockk(relaxed = true),
            mockk(relaxed = true),
            learningPaused = { false },
        )
    }

    @Test
    fun `debounced save during active project writes nothing until archive`() =
        runBlocking {
            val saved = mutableListOf<UserBrain>()
            val engine = recordingEngine(saved)
            engine.startProject()
            engine.onVideoInteraction(video("prov-1", "Quantum gravity explained simply"), InteractionType.LIKED)

            // Flushing a pending debounce while the project is active must not persist proof
            // of provisional learning.
            engine.awaitWrites()
            assertThat(saved).isEmpty()
            assertThat(engine.getBrainSnapshot().globalVector.topics).isNotEmpty()

            engine.archiveProject()
            assertThat(saved).hasSize(1)
            assertThat(saved.single().globalVector.topics).isEmpty()

            engine.onVideoInteraction(video("after-1", "Relativity and spacetime basics"), InteractionType.LIKED)
            engine.awaitWrites()
            assertThat(saved).hasSize(2)
            assertThat(saved.last().globalVector.topics).isNotEmpty()
            engine.shutdown()
        }

    @Test
    fun `debounced save during active project writes nothing and promote saves once`() =
        runBlocking {
            val saved = mutableListOf<UserBrain>()
            val engine = recordingEngine(saved)
            engine.startProject()
            engine.onVideoInteraction(video("prov-2", "Quantum gravity explained simply"), InteractionType.LIKED)
            engine.awaitWrites()
            assertThat(saved).isEmpty()

            assertThat(engine.promoteProject("proj-save-isolation")).isTrue()
            assertThat(saved).hasSize(1)
            assertThat(saved.single().globalVector.topics).isNotEmpty()
            assertThat(engine.promoteProject("proj-save-isolation")).isFalse()
            assertThat(saved).hasSize(1)
            engine.shutdown()
        }
}
