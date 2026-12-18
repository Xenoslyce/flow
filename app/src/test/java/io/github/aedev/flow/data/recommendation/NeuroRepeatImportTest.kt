package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** V12: importing the same watchlist twice must not re-learn vectors or double-count credit. */
class NeuroRepeatImportTest {
    private fun engineWith(brain: UserBrain): FlowNeuroEngine {
        val storage: NeuroStorage =
            mockk(relaxed = true) {
                coEvery { load() } returns brain
            }
        return FlowNeuroEngine(mockk(relaxed = true), storage, mockk<NeuroContentStore>(relaxed = true))
    }

    private fun watchlist(): List<Video> {
        val titles =
            listOf(
                "Woodworking joinery project one",
                "Woodworking joinery project two",
                "Synthwave bass tutorial",
                "Synthwave sound design walkthrough",
                "Chess endgame drills",
                "Chess opening traps",
                "Espresso dialing in guide",
                "Espresso roast comparison",
                "Kotlin coroutines explained",
                "Compose performance basics",
                "Synthwave drum machines",
                "Woodworking hand planes",
            )
        return titles.mapIndexed { index, title ->
            Video(
                id = "list-${(index + 1).toString().padStart(2, '0')}",
                title = title,
                channelName = "Channel ${index + 1}",
                channelId = "UC${(index + 1).toString().padStart(2, '0')}",
                thumbnailUrl = "",
                duration = 600,
                viewCount = 1_000L,
                uploadDate = "",
                timestamp = 1_000_000L - index,
            )
        }
    }

    @Test
    fun `second import of the same watchlist changes nothing`() =
        runBlocking<Unit> {
            val engine = engineWith(UserBrain())
            val videos = watchlist()

            engine.bootstrapFromWatchHistory(videos)
            val first = engine.getBrainSnapshot()
            engine.bootstrapFromWatchHistory(videos)
            val second = engine.getBrainSnapshot()
            engine.shutdown()

            assertThat(first.totalInteractions).isEqualTo(12)
            assertThat(second.totalInteractions).isEqualTo(12)
            assertThat(second.globalVector.topics).isEqualTo(first.globalVector.topics)
            assertThat(second.channelScores).isEqualTo(first.channelScores)
            assertThat(second.topicAffinities).isEqualTo(first.topicAffinities)
            assertThat(second.topicEvidence).isEqualTo(first.topicEvidence)
            assertThat(second.idfTotalDocuments).isEqualTo(first.idfTotalDocuments)
            assertThat(second.watchHistoryMap.keys).containsExactlyElementsIn(videos.map { it.id })
        }

    @Test
    fun `a new video added to the next import is the only one learned`() =
        runBlocking<Unit> {
            val engine = engineWith(UserBrain())
            val videos = watchlist()

            engine.bootstrapFromWatchHistory(videos)
            val first = engine.getBrainSnapshot()
            val extra =
                Video(
                    id = "list-13",
                    title = "Espresso milk texture basics",
                    channelName = "Channel 13",
                    channelId = "UC13",
                    thumbnailUrl = "",
                    duration = 600,
                    viewCount = 1_000L,
                    uploadDate = "",
                    timestamp = 999_000L,
                )
            engine.bootstrapFromWatchHistory(videos + extra)
            val second = engine.getBrainSnapshot()
            engine.shutdown()

            assertThat(second.totalInteractions).isEqualTo(first.totalInteractions + 1)
            assertThat(second.watchHistoryMap.keys).containsExactlyElementsIn(videos.map { it.id } + extra.id)
        }
}
