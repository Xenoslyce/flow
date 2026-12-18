package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test

/**
 * ULTRA-064 refinements (Astra 2026-12-17): one bounded, trait-faithful signal per persona.
 * Tests matched pairs, neutrality on absent/sparse signals, and placement before gates.
 */
class NeuroPersonaBehaviorTest {
    private fun video(
        id: String,
        title: String = "Sample video",
        duration: Int = 600,
        channelId: String = "ch-1",
        isLive: Boolean = false,
        isUpcoming: Boolean = false,
        isScheduledLive: Boolean = false,
    ) = Video(
        id = id,
        title = title,
        channelName = "Channel",
        channelId = channelId,
        thumbnailUrl = "",
        duration = duration,
        viewCount = 1_000L,
        uploadDate = "",
        isLive = isLive,
        isUpcoming = isUpcoming,
        isScheduledLive = isScheduledLive,
    )

    private fun vector(
        complexity: Double = 0.5,
        topics: Map<String, Double> = mapOf("physics" to 0.6),
    ) = ContentVector(topics = topics, complexity = complexity)

    private fun brain(channelScores: Map<String, Double> = emptyMap()) = UserBrain(totalInteractions = 100, channelScores = channelScores)

    private fun bonus(
        v: Video,
        vec: ContentVector = vector(),
        p: FlowPersona,
        relevance: Double = 0.5,
        b: UserBrain = brain(),
    ) = NeuroScoring.personaRankingBonus(v, vec, p, relevance, b)

    @Test
    fun `audiophile nudges music tracks only`() {
        val music = video("music", "Official Audio Song", 240)
        val lecture = video("lecture", "Physics lecture", 240)
        assertThat(bonus(music, p = FlowPersona.AUDIOPHILE)).isEqualTo(NeuroScoring.PERSONA_AUDIOPHILE_MUSIC_BONUS)
        assertThat(bonus(lecture, p = FlowPersona.AUDIOPHILE)).isEqualTo(0.0)
    }

    @Test
    fun `livewire nudges only currently playable live streams`() {
        assertThat(bonus(video("live", isLive = true), p = FlowPersona.LIVEWIRE))
            .isEqualTo(NeuroScoring.PERSONA_LIVEWIRE_LIVE_BONUS)
        assertThat(bonus(video("up", isUpcoming = true), p = FlowPersona.LIVEWIRE)).isEqualTo(0.0)
        assertThat(bonus(video("sched", isScheduledLive = true), p = FlowPersona.LIVEWIRE)).isEqualTo(0.0)
        assertThat(bonus(video("prem", "World Premiere editing tutorial"), p = FlowPersona.LIVEWIRE)).isEqualTo(0.0)
    }

    @Test
    fun `binger prefers familiar-channel continuation not raw duration`() {
        val familiar = brain(channelScores = mapOf("familiar" to 0.85))
        val shortEpisode = bonus(video("ep", duration = 720, channelId = "familiar"), p = FlowPersona.BINGER, b = familiar)
        val longEpisode = bonus(video("ep2", duration = 3600, channelId = "familiar"), p = FlowPersona.BINGER, b = familiar)
        assertThat(shortEpisode).isGreaterThan(0.0)
        // Continuity proxy does not scale with duration.
        assertThat(longEpisode).isEqualTo(shortEpisode)
        // Unfamiliar channel gets nothing even for an hour-long upload.
        val unrelatedHour = bonus(video("other", duration = 3600, channelId = "unknown"), p = FlowPersona.BINGER)
        assertThat(unrelatedHour).isEqualTo(0.0)
        assertThat(shortEpisode).isGreaterThan(unrelatedHour)
    }

    @Test
    fun `deep diver rewards sustained long-form only when relevant`() {
        val long = video("long", duration = 3600)
        val relevantLong = bonus(long, p = FlowPersona.DEEP_DIVER, relevance = 0.5)
        assertThat(relevantLong).isEqualTo(NeuroScoring.PERSONA_DEEP_DIVER_DURATION_MAX_BONUS)
        val irrelevantLong = bonus(long, p = FlowPersona.DEEP_DIVER, relevance = 0.0)
        assertThat(irrelevantLong).isEqualTo(0.0)
        val shortRelevant = bonus(video("short", duration = 300), p = FlowPersona.DEEP_DIVER, relevance = 0.5)
        assertThat(shortRelevant).isEqualTo(0.0)
        val partial = bonus(long, p = FlowPersona.DEEP_DIVER, relevance = NeuroScoring.PERSONA_RELEVANCE_FULL_SCORE / 2)
        assertThat(partial).isLessThan(relevantLong)
        assertThat(partial).isGreaterThan(0.0)
    }

    @Test
    fun `scholar rewards supported complexity independent of length`() {
        val complex = vector(complexity = 1.0)
        val shortComplex = bonus(video("s", duration = 300), complex, FlowPersona.SCHOLAR, relevance = 0.5)
        val longComplex = bonus(video("l", duration = 3600), complex, FlowPersona.SCHOLAR, relevance = 0.5)
        assertThat(shortComplex).isEqualTo(NeuroScoring.PERSONA_SCHOLAR_COMPLEXITY_BONUS)
        assertThat(longComplex).isEqualTo(shortComplex)
        assertThat(bonus(video("a"), complex, FlowPersona.SCHOLAR, relevance = 0.0)).isEqualTo(0.0)
        assertThat(bonus(video("a"), vector(complexity = 0.0), FlowPersona.SCHOLAR, relevance = 0.5)).isEqualTo(0.0)
    }

    @Test
    fun `skimmer favors concise content and never treats unknown duration as short`() {
        val short = bonus(video("s", duration = 300), p = FlowPersona.SKIMMER)
        val medium = bonus(video("m", duration = 600), p = FlowPersona.SKIMMER)
        val long = bonus(video("l", duration = 1800), p = FlowPersona.SKIMMER)
        assertThat(short).isEqualTo(NeuroScoring.PERSONA_SKIMMER_SHORT_MAX_BONUS)
        assertThat(short).isGreaterThan(medium)
        assertThat(medium).isGreaterThan(0.0)
        assertThat(long).isEqualTo(0.0)
        // Unknown duration is 0 -> no short bonus.
        assertThat(bonus(video("u", duration = 0), p = FlowPersona.SKIMMER)).isEqualTo(0.0)
    }

    @Test
    fun `night owl strengthens only well-supported late buckets`() {
        val base = 0.2
        val strongNight =
            NeuroScoring.personaContextWeight(base, FlowPersona.NIGHT_OWL, TimeBucket.WEEKDAY_NIGHT, 1.0)
        assertThat(strongNight).isEqualTo(base * NeuroScoring.NIGHT_OWL_CONTEXT_MULTIPLIER)
        assertThat(
            NeuroScoring.personaContextWeight(0.4, FlowPersona.NIGHT_OWL, TimeBucket.WEEKEND_NIGHT, 1.0),
        ).isEqualTo(NeuroScoring.NIGHT_OWL_CONTEXT_WEIGHT_CAP)
        // Noon counterexample: daytime context weighting is unchanged.
        assertThat(
            NeuroScoring.personaContextWeight(base, FlowPersona.NIGHT_OWL, TimeBucket.WEEKDAY_AFTERNOON, 1.0),
        ).isEqualTo(base)
        // Sparse late evidence stays neutral.
        assertThat(
            NeuroScoring.personaContextWeight(base, FlowPersona.NIGHT_OWL, TimeBucket.WEEKDAY_NIGHT, 0.2),
        ).isEqualTo(base)
        for (other in FlowPersona.entries - FlowPersona.NIGHT_OWL) {
            assertThat(
                NeuroScoring.personaContextWeight(base, other, TimeBucket.WEEKDAY_NIGHT, 1.0),
            ).isEqualTo(base)
        }
    }

    @Test
    fun `personas without an additive bonus return zero`() {
        val long = video("long", duration = 3600)
        val complex = vector(complexity = 1.0)
        for (p in listOf(FlowPersona.NIGHT_OWL, FlowPersona.SPECIALIST, FlowPersona.EXPLORER, FlowPersona.INITIATE)) {
            assertThat(bonus(long, complex, p)).isEqualTo(0.0)
        }
    }

    private fun params(
        brain: UserBrain,
        persona: FlowPersona,
        wContext: Double = 0.4,
    ) = ScoringParams(
        brain = brain,
        userSubs = emptySet(),
        timeContextVector = brain.globalVector,
        wPersonality = 0.4,
        wContext = wContext,
        wNovelty = 0.2,
        isColdStart = false,
        isOnboarding = false,
        onboardingWarmup = 0.5,
        lemmatizedPreferred = emptySet(),
        sessionTopics = emptyList(),
        sessionVideoCount = 0,
        impressions = emptyMap(),
        watchHistory = emptyMap(),
        recentInteractions = emptyList(),
        candidatePoolSize = 100,
        now = 1_800_000_000_000L,
        persona = persona,
    )

    @Test
    fun `persona signal reaches scoreCandidate matched pairs`() {
        val b = brain(channelScores = mapOf("familiar" to 0.9))
        val vec = vector(complexity = 0.5)
        val longRelevant = video("long", duration = 3600, channelId = "ch-1")
        val diver = NeuroScoring.scoreCandidate(longRelevant, vec, params(b, FlowPersona.DEEP_DIVER))
        val explorer = NeuroScoring.scoreCandidate(longRelevant, vec, params(b, FlowPersona.EXPLORER))
        assertThat(diver).isGreaterThan(explorer)

        val shortVideo = video("short", duration = 300)
        val skimmer = NeuroScoring.scoreCandidate(shortVideo, vec, params(b, FlowPersona.SKIMMER))
        val explorerShort = NeuroScoring.scoreCandidate(shortVideo, vec, params(b, FlowPersona.EXPLORER))
        assertThat(skimmer).isGreaterThan(explorerShort)

        val familiarEpisode = video("ep", duration = 720, channelId = "familiar")
        val binger = NeuroScoring.scoreCandidate(familiarEpisode, vec, params(b, FlowPersona.BINGER))
        val explorerEp = NeuroScoring.scoreCandidate(familiarEpisode, vec, params(b, FlowPersona.EXPLORER))
        assertThat(binger).isGreaterThan(explorerEp)
    }

    @Test
    fun `watched or suppressed candidate is not rescued by persona bonus`() {
        val b = brain(channelScores = mapOf("ch-1" to 0.9))
        val vec = vector(complexity = 0.8)
        val long = video("long", duration = 3600)
        val baseParams = params(b, FlowPersona.DEEP_DIVER)
        val watchedParams =
            baseParams.copy(
                watchHistory = mapOf("long" to WatchEntry(percentWatched = 0.95f, timestamp = 1_800_000_000_000L)),
            )
        val fresh = NeuroScoring.scoreCandidate(long, vec, baseParams)
        val watched = NeuroScoring.scoreCandidate(long, vec, watchedParams)
        assertThat(watched).isLessThan(fresh)
    }
}
