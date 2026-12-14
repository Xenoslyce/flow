package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.eval.NeuroLearningBenchmark
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * ULTRA-053 (V01/V02/V24): a temporary project learns provisionally on top of the Deep Flow
 * pattern. Archive withdraws that learning (explicit rejections stick), promote keeps it
 * exactly once, and replaying one video counts one document however often it is watched.
 */
class NeuroProjectSeamTest {
    private fun video(
        id: String,
        title: String,
    ) = Video(id, title, "Physics Lab", "ch-physics", "", 900, 1L, uploadDate = "")

    @Test
    fun `archive withdraws provisional learning but keeps explicit rejection`() {
        runBlocking {
            val engine = NeuroLearningBenchmark.engine(UserBrain())
            val watched = video("tutorial-1", "Quantum gravity explained simply")
            val rejected = video("rejected-1", "Quantum gravity news today")

            engine.startProject()
            repeat(10) { engine.onVideoInteraction(watched, InteractionType.WATCHED, 0.9f) }
            engine.markNotInterested(rejected)
            assertThat(engine.getBrainSnapshot().globalVector.topics).isNotEmpty()

            engine.archiveProject()
            val brain = engine.getBrainSnapshot()
            engine.shutdown()

            assertThat(brain.globalVector.topics).isEmpty()
            assertThat(brain.suppressedVideoIds.keys).containsExactly("rejected-1")
        }
    }

    @Test
    fun `promote keeps learning exactly once`() {
        runBlocking {
            val engine = NeuroLearningBenchmark.engine(UserBrain())
            engine.startProject()
            engine.onVideoInteraction(video("t1", "Quantum gravity explained simply"), InteractionType.WATCHED, 0.9f)

            assertThat(engine.promoteProject("proj-1")).isTrue()
            val afterFirst = engine.getBrainSnapshot()
            assertThat(engine.promoteProject("proj-1")).isFalse()
            assertThat(engine.getBrainSnapshot().globalVector.topics).isEqualTo(afterFirst.globalVector.topics)
            engine.shutdown()
            assertThat(afterFirst.globalVector.topics).isNotEmpty()
        }
    }

    @Test
    fun `replaying one video counts one document unlike ten distinct videos`() {
        runBlocking {
            val same = NeuroLearningBenchmark.engine(UserBrain(idfTotalDocuments = 100))
            val one = video("chapter-1", "Quantum gravity explained simply")
            repeat(10) { same.onVideoInteraction(one, InteractionType.WATCHED, 0.9f) }
            val sameDocs = same.getBrainSnapshot().idfTotalDocuments
            same.shutdown()

            val distinct = NeuroLearningBenchmark.engine(UserBrain(idfTotalDocuments = 100))
            repeat(10) { i ->
                distinct.onVideoInteraction(video("chapter-$i", "Quantum gravity explained simply part $i"), InteractionType.WATCHED, 0.9f)
            }
            val distinctDocs = distinct.getBrainSnapshot().idfTotalDocuments
            distinct.shutdown()

            assertThat(sameDocs).isEqualTo(101)
            assertThat(distinctDocs).isEqualTo(110)
        }
    }
}
