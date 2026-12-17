package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.eval.NeuroEval
import org.junit.Test

/** ULTRA-069: one strongest exposure multiplier instead of stacking penalties. */
class NeuroRepetitionPenaltyTest {
    private val now = 1_700_000_000_000L

    private fun video(
        id: String,
        title: String = "python tutorial",
        isShort: Boolean = false,
    ) = Video(
        id = id,
        title = title,
        channelName = "Channel",
        channelId = "ch",
        thumbnailUrl = "",
        duration = if (isShort) 20 else 600,
        viewCount = 10_000L,
        uploadDate = "2 weeks ago",
        isShort = isShort,
    )

    private fun params(
        brain: UserBrain,
        impressions: Map<String, ImpressionEntry> = emptyMap(),
        watchHistory: Map<String, WatchEntry> = emptyMap(),
        poolSize: Int = 30,
    ) = NeuroEval.params(
        brain = brain,
        poolSize = poolSize,
        impressions = impressions,
        watchHistory = watchHistory,
        now = now,
    )

    @Test
    fun `watched video gets the strongest single repetition penalty not a product`() {
        val v = video("v1")
        val brain =
            UserBrain(
                totalInteractions = 200,
                feedHistory = mapOf("v1" to FeedEntry(lastShown = now - 3_600_000L, showCount = 5)),
            )
        val p =
            params(
                brain = brain,
                impressions = mapOf("v1" to ImpressionEntry(count = 5, lastSeen = now)),
                watchHistory = mapOf("v1" to WatchEntry(0.9f, now)),
            )

        val impression = NeuroScoring.calculateImpressionPenalty(p.impressions["v1"], now)
        val feed = NeuroScoring.calculateFeedHistoryPenalty("v1", brain.feedHistory, now, p.candidatePoolSize)
        val watched = NeuroScoring.calculateWatchedPenalty(v, p.watchHistory["v1"])
        val stacked = impression * feed * watched

        assertThat(impression).isEqualTo(NeuroScoring.IMPRESSION_PENALTY_HEAVY)
        assertThat(watched).isEqualTo(NeuroScoring.WATCHED_PENALTY_FULL)
        assertThat(NeuroScoring.calculateRepetitionPenalty(v, p)).isEqualTo(watched)
        assertThat(stacked).isLessThan(watched)
    }

    @Test
    fun `unwatched repeatedly shown video uses strongest exposure signal without stacking`() {
        val v = video("v2")
        val brain =
            UserBrain(
                totalInteractions = 200,
                feedHistory = mapOf("v2" to FeedEntry(lastShown = now - 3_600_000L, showCount = 5)),
            )
        val p =
            params(
                brain = brain,
                impressions = mapOf("v2" to ImpressionEntry(count = 5, lastSeen = now)),
            )

        val impression = NeuroScoring.calculateImpressionPenalty(p.impressions["v2"], now)
        val feed = NeuroScoring.calculateFeedHistoryPenalty("v2", brain.feedHistory, now, p.candidatePoolSize)
        val implicit = NeuroScoring.calculateImplicitDisinterestPenalty("v2", brain.feedHistory, emptyMap(), now)
        val repetition = NeuroScoring.calculateRepetitionPenalty(v, p)

        assertThat(repetition).isEqualTo(minOf(impression, feed, implicit))
        assertThat(repetition).isGreaterThan(impression * feed * implicit)
    }

    @Test
    fun `score candidate applies repetition multiplier exactly once`() {
        val v = video("v3")
        val vector = NeuroEval.vec("python" to 0.9)
        val brain =
            UserBrain(
                totalInteractions = 200,
                globalVector = ContentVector(topics = mapOf("python" to 0.8)),
                feedHistory = mapOf("v3" to FeedEntry(lastShown = now - 3_600_000L, showCount = 5)),
            )
        val exposed = params(brain, impressions = mapOf("v3" to ImpressionEntry(5, now)))
        val clean = params(UserBrain(totalInteractions = 200, globalVector = ContentVector(topics = mapOf("python" to 0.8))))
        val expectedFactor = NeuroScoring.calculateRepetitionPenalty(v, exposed)
        val exposedScore = NeuroScoring.scoreCandidate(v, vector, exposed)
        val cleanScore = NeuroScoring.scoreCandidate(v, vector, clean)

        assertThat(exposedScore / cleanScore).isWithin(1e-9).of(expectedFactor)
    }

    @Test
    fun `short re-seen penalty joins the same single multiplier`() {
        val v = video("s1", isShort = true)
        val brain =
            UserBrain(
                totalInteractions = 200,
                seenShortsHistory = mapOf("s1" to now),
            )
        val penalty = NeuroScoring.calculateRepetitionPenalty(v, params(brain))

        assertThat(penalty).isEqualTo(NeuroScoring.SEEN_SHORT_PENALTY)
    }
}
