package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.eval.NeuroLearningBenchmark
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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

    private fun recordingEngine(
        saved: MutableList<UserBrain>,
        coWatch: NeuroCoWatchStore = mockk(relaxed = true),
        category: NeuroCategoryStore = mockk(relaxed = true),
        content: NeuroContentStore = mockk(relaxed = true) { every { topicsFor(any()) } returns null },
    ): FlowNeuroEngine {
        val storage: NeuroStorage =
            mockk(relaxed = true) {
                coEvery { load() } returns UserBrain()
                coEvery { save(any()) } answers {
                    saved += firstArg<UserBrain>()
                    Unit
                }
            }
        return FlowNeuroEngine(mockk(relaxed = true), storage, content, category, coWatch, learningPaused = { false })
    }

    @Test
    fun `archive restores document counting and live state`() =
        runBlocking {
            val engine = NeuroLearningBenchmark.engine(UserBrain(idfTotalDocuments = 100))
            engine.startProject()
            val watched = video("provisional-1", "Quantum gravity explained simply")
            repeat(3) { engine.onVideoInteraction(watched, InteractionType.WATCHED, 0.9f) }
            assertThat(engine.getBrainSnapshot().idfTotalDocuments).isGreaterThan(100)
            engine.archiveProject()
            val docs = engine.getBrainSnapshot().idfTotalDocuments
            assertThat(docs).isEqualTo(100)
            // Live counters were restored too: the next new video counts as 101, not from
            // the provisional count (103+) or reset (0).
            engine.onVideoInteraction(video("post-1", "Relativity and spacetime basics"), InteractionType.WATCHED, 0.9f)
            val afterPost = engine.getBrainSnapshot().idfTotalDocuments
            engine.shutdown()
            assertThat(afterPost).isEqualTo(101)
        }

    @Test
    fun `promote requires an active project and persists exactly once`() =
        runBlocking {
            val saved = mutableListOf<UserBrain>()
            val engine = recordingEngine(saved)
            assertThat(engine.promoteProject("p1")).isFalse()
            engine.startProject()
            engine.onVideoInteraction(video("liked-1", "Quantum gravity explained simply"), InteractionType.LIKED)
            val savesBefore = saved.size
            assertThat(engine.promoteProject("p1")).isTrue()
            assertThat(saved.size).isGreaterThan(savesBefore)
            assertThat(engine.promoteProject("p1")).isFalse()
            assertThat(engine.getBrainSnapshot().globalVector.topics).isNotEmpty()
            engine.shutdown()
        }

    @Test
    fun `co-watch writes are deferred during project and flushed on promote`() =
        runBlocking {
            val coWatch = mockk<NeuroCoWatchStore>(relaxed = true)
            val engine = recordingEngine(mutableListOf(), coWatch)
            val seed = video("seed-1", "Physics lecture")
            val related = listOf(video("rel-1", "Physics notes"))
            engine.startProject()
            engine.noteRelated(seed.id, related)
            engine.onVideoInteraction(seed, InteractionType.LIKED)
            verify(exactly = 0) { coWatch.record(any(), any(), any(), any()) }
            assertThat(engine.promoteProject("p2")).isTrue()
            verify(exactly = 1) { coWatch.record(seed.id, seed.channelId, related, any()) }
            engine.shutdown()
        }

    @Test
    fun `co-watch writes are dropped on archive`() =
        runBlocking {
            val coWatch = mockk<NeuroCoWatchStore>(relaxed = true)
            val engine = recordingEngine(mutableListOf(), coWatch)
            val seed = video("seed-2", "Physics lecture")
            engine.startProject()
            engine.noteRelated(seed.id, listOf(video("rel-2", "Physics notes")))
            engine.onVideoInteraction(seed, InteractionType.LIKED)
            engine.archiveProject()
            verify(exactly = 0) { coWatch.record(any(), any(), any(), any()) }
            engine.shutdown()
        }

    @Test
    fun `failed promote save keeps project active and retry succeeds`() =
        runBlocking {
            var fail = true
            var saves = 0
            val storage =
                mockk<NeuroStorage>(relaxed = true) {
                    coEvery { load() } returns UserBrain()
                    coEvery { save(any()) } answers {
                        saves++
                        if (fail) throw java.io.IOException("disk full")
                        Unit
                    }
                }
            val content = mockk<NeuroContentStore>(relaxed = true) { every { topicsFor(any()) } returns null }
            val engine =
                FlowNeuroEngine(
                    mockk(relaxed = true),
                    storage,
                    content,
                    mockk(relaxed = true),
                    mockk(relaxed = true),
                    learningPaused = { false },
                )
            engine.startProject()
            engine.onVideoInteraction(video("liked-2", "Quantum gravity explained simply"), InteractionType.LIKED)
            var failed = false
            try {
                engine.promoteProject("p-retry")
            } catch (e: java.io.IOException) {
                failed = true
            }
            assertThat(failed).isTrue()
            fail = false
            assertThat(engine.promoteProject("p-retry")).isTrue()
            assertThat(engine.getBrainSnapshot().globalVector.topics).isNotEmpty()
            engine.shutdown()
        }

    @Test
    fun `failed archive save keeps project active and retry succeeds`() =
        runBlocking {
            var fail = true
            val storage =
                mockk<NeuroStorage>(relaxed = true) {
                    coEvery { load() } returns UserBrain()
                    coEvery { save(any()) } answers {
                        if (fail) throw java.io.IOException("disk full")
                        Unit
                    }
                }
            val content = mockk<NeuroContentStore>(relaxed = true) { every { topicsFor(any()) } returns null }
            val engine =
                FlowNeuroEngine(
                    mockk(relaxed = true),
                    storage,
                    content,
                    mockk(relaxed = true),
                    mockk(relaxed = true),
                    learningPaused = { false },
                )
            engine.startProject()
            engine.onVideoInteraction(video("liked-3", "Quantum gravity explained simply"), InteractionType.LIKED)
            var failed = false
            try {
                engine.archiveProject()
            } catch (e: java.io.IOException) {
                failed = true
            }
            assertThat(failed).isTrue()
            // Project still active with provisional learning until a successful archive.
            assertThat(engine.getBrainSnapshot().globalVector.topics).isNotEmpty()
            fail = false
            engine.archiveProject()
            assertThat(engine.getBrainSnapshot().globalVector.topics).isEmpty()
            engine.shutdown()
        }
}
