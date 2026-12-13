package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

/**
 * ULTRA-062: discovery generation and rank snapshots must not serialize behind the brain lock
 * for their whole duration, and rank must read a deep-copied impression snapshot. These are
 * completion smoke tests: the races they guard against are timing-dependent and cannot be
 * reproduced deterministically on the JVM; the structural fix is in the snapshot/lock code.
 */
class NeuroLockRefactorTest {
    private val storage: NeuroStorage =
        mockk(relaxed = true) {
            coEvery { load() } returns UserBrain()
            coEvery { save(any()) } returns Unit
        }
    private val engine =
        FlowNeuroEngine(
            mockk(relaxed = true),
            storage,
            mockk<NeuroContentStore>(relaxed = true),
            learningPaused = { false },
        )

    private fun video(id: String) =
        Video(
            id = id,
            title = "video $id",
            channelId = "ch_$id",
            channelName = "Channel $id",
            thumbnailUrl = "",
            duration = 600,
            viewCount = 50_000L,
            likeCount = 0L,
            uploadDate = "2 weeks ago",
            isLive = false,
            isShort = false,
        )

    @Test
    fun `discovery generation completes while impressions are recorded`() {
        runBlocking {
            val queries =
                withTimeout(15_000) {
                    val recording =
                        async(Dispatchers.Default) {
                            repeat(50) { engine.recordFeedImpressions(listOf("imp$it")) }
                        }
                    val generated = async(Dispatchers.Default) { engine.generateDiscoveryQueries() }
                    awaitAll(recording, generated)[1] as List<String>
                }
            assertThat(queries).isNotEmpty()
        }
    }

    @Test
    fun `rank completes while impressions mutate and loses no recordings`() {
        runBlocking {
            val ranked =
                withTimeout(15_000) {
                    val recording =
                        async(Dispatchers.Default) {
                            repeat(50) { engine.recordFeedImpressions(listOf("imp$it")) }
                        }
                    val ranking =
                        async(Dispatchers.Default) {
                            engine.rank(listOf(video("v1"), video("v2")), emptySet())
                        }
                    awaitAll(recording, ranking)
                }
            assertThat(ranked).isNotEmpty()
            assertThat(engine.getBrainSnapshot().feedHistory.keys)
                .containsAtLeastElementsIn((0 until 50).map { "imp$it" })
        }
    }
}
