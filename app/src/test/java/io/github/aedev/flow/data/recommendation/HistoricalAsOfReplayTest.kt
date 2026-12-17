package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.eval.NeuroEval
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * V29: historical replay must drop future-dated events before fitting the brain
 * and before scoring at the as-of clock.
 */
class HistoricalAsOfReplayTest {
    private val asOf = 1_800_000_000_000L

    private data class Event(
        val type: InteractionType,
        val video: Video,
        val atEpochMs: Long,
        val percentWatched: Float = 1f,
    )

    private fun videoOf(
        id: String,
        title: String,
        channelId: String,
        duration: Int = 600,
    ) = Video(
        id = id,
        title = title,
        channelName = "Channel $id",
        channelId = channelId,
        thumbnailUrl = "",
        duration = duration,
        viewCount = 10_000L,
        uploadDate = "2 weeks ago",
        timestamp = asOf - 86_400_000L,
    )

    private val pastEvents =
        listOf(
            Event(
                InteractionType.LIKED,
                videoOf("syn-chess-1", "Chess openings explained", "ch-chess"),
                atEpochMs = asOf - 10_000L,
            ),
            Event(
                InteractionType.WATCHED,
                videoOf("syn-guitar-1", "Guitar chord practice", "ch-guitar"),
                atEpochMs = asOf - 5_000L,
                percentWatched = 0.9f,
            ),
        )

    private val futureEvents =
        listOf(
            Event(
                InteractionType.LIKED,
                videoOf("syn-wave-1", "Synthwave mix 1984", "ch-wave"),
                atEpochMs = asOf + 604_800_000L,
            ),
            Event(
                InteractionType.WATCHED,
                videoOf("syn-wave-1", "Synthwave mix 1984", "ch-wave"),
                atEpochMs = asOf + 604_800_000L,
                percentWatched = 1f,
            ),
            Event(
                InteractionType.LIKED,
                videoOf("syn-wave-2", "Retrowave night drive", "ch-wave"),
                atEpochMs = asOf + 604_800_000L,
            ),
        )

    private fun engine(): FlowNeuroEngine {
        val storage: NeuroStorage =
            mockk(relaxed = true) {
                coEvery { load() } returns UserBrain(idfTotalDocuments = 5, languageProfile = "en")
                coEvery { save(any()) } returns Unit
            }
        val contentStore: NeuroContentStore =
            mockk(relaxed = true) {
                every { topicsFor(any()) } returns null
            }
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

    private fun fitAsOf(events: List<Event>): UserBrain =
        runBlocking {
            val engine = engine()
            events
                .filter { it.atEpochMs <= asOf }
                .sortedBy { it.atEpochMs }
                .forEach { event ->
                    engine.onVideoInteraction(event.video, event.type, event.percentWatched)
                }
            val brain = engine.getBrainSnapshot()
            engine.shutdown()
            brain
        }

    private fun score(
        brain: UserBrain,
        video: Video,
    ): Double {
        val vector = NeuroTokenizer().extractFeatures(video, IdfSnapshot(emptyMap(), 0))
        return NeuroScoring.scoreCandidate(video, vector, NeuroEval.params(brain, now = asOf))
    }

    @Test
    fun `as-of replay learns past topics and excludes future-only likes`() {
        val brain = fitAsOf(pastEvents + futureEvents)

        assertThat(brain.globalVector.topics.keys).containsAtLeast("chess", "guitar")
        assertThat(brain.globalVector.topics.keys)
            .containsNoneOf("synthwave", "retrowave", "wave")
    }

    @Test
    fun `as-of replay ranking is identical with future events removed before fitting`() {
        val filteredAll = fitAsOf(pastEvents + futureEvents)
        val pastOnly = fitAsOf(pastEvents)
        val chessCandidate = videoOf("syn-chess-2", "Chess endgames: pawn structure", "ch-chess")
        val waveCandidate = videoOf("syn-wave-3", "Synthwave compilation 2", "ch-wave")

        val withFutureFiltered =
            listOf(chessCandidate, waveCandidate).sortedByDescending { score(filteredAll, it) }
        val withoutFuture = listOf(chessCandidate, waveCandidate).sortedByDescending { score(pastOnly, it) }

        assertThat(withFutureFiltered.map { it.id }).isEqualTo(withoutFuture.map { it.id })
        assertThat(withFutureFiltered.map { it.id }).containsExactly("syn-chess-2", "syn-wave-3").inOrder()
        assertThat(score(filteredAll, waveCandidate)).isEqualTo(score(pastOnly, waveCandidate))
        assertThat(filteredAll.globalVector.topics).isEqualTo(pastOnly.globalVector.topics)
    }
}
