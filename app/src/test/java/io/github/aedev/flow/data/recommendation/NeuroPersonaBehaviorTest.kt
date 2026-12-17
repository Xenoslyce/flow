package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test

/**
 * ULTRA-064: every FlowPersona turns its described trait into a measurable ranking signal.
 * Specialist/Explorer/Initiate act through exploration weight and onboarding (existing);
 * Night Owl through context weight; the rest through personaRankingBonus.
 */
class NeuroPersonaBehaviorTest {
    private fun video(
        id: String,
        title: String = "Sample video",
        duration: Int = 600,
        isLive: Boolean = false,
        isUpcoming: Boolean = false,
        titleIsPremiere: Boolean = false,
    ) = Video(
        id = id,
        title = if (titleIsPremiere) "World Premiere $title" else title,
        channelName = "Channel",
        channelId = "ch-1",
        thumbnailUrl = "",
        duration = duration,
        viewCount = 1_000L,
        uploadDate = "",
        isLive = isLive,
        isUpcoming = isUpcoming,
    )

    private fun vector(
        complexity: Double = 0.5,
        topics: Map<String, Double> = mapOf("physics" to 0.6),
    ) = ContentVector(topics = topics, complexity = complexity)

    @Test
    fun `audiophile favors music tracks`() {
        val music = video("music", "Official Audio Song", 240)
        val lecture = video("lecture", "Physics lecture", 240)
        assertThat(
            NeuroScoring.personaRankingBonus(music, vector(), FlowPersona.AUDIOPHILE),
        ).isEqualTo(NeuroScoring.PERSONA_AUDIOPHILE_MUSIC_BONUS)
        assertThat(
            NeuroScoring.personaRankingBonus(lecture, vector(), FlowPersona.AUDIOPHILE),
        ).isEqualTo(0.0)
    }

    @Test
    fun `livewire favors live upcoming and premiere content`() {
        assertThat(
            NeuroScoring.personaRankingBonus(video("live", isLive = true), vector(), FlowPersona.LIVEWIRE),
        ).isEqualTo(NeuroScoring.PERSONA_LIVEWIRE_LIVE_BONUS)
        assertThat(
            NeuroScoring.personaRankingBonus(video("up", isUpcoming = true), vector(), FlowPersona.LIVEWIRE),
        ).isEqualTo(NeuroScoring.PERSONA_LIVEWIRE_LIVE_BONUS)
        assertThat(
            NeuroScoring.personaRankingBonus(video("prem", titleIsPremiere = true), vector(), FlowPersona.LIVEWIRE),
        ).isEqualTo(NeuroScoring.PERSONA_LIVEWIRE_LIVE_BONUS)
        assertThat(
            NeuroScoring.personaRankingBonus(video("normal"), vector(), FlowPersona.LIVEWIRE),
        ).isEqualTo(0.0)
    }

    @Test
    fun `binger and deep diver favor longer watches, deep diver more strongly`() {
        val hour = video("hour", duration = 3600)
        val halfHour = video("half", duration = 1800)
        val short = video("short", duration = 300)
        val bingerHour =
            NeuroScoring.personaRankingBonus(hour, vector(), FlowPersona.BINGER)
        val bingerHalf =
            NeuroScoring.personaRankingBonus(halfHour, vector(), FlowPersona.BINGER)
        assertThat(bingerHour).isEqualTo(NeuroScoring.PERSONA_BINGER_DURATION_MAX_BONUS)
        assertThat(bingerHour).isGreaterThan(bingerHalf)
        assertThat(bingerHalf).isGreaterThan(0.0)
        val diverHour =
            NeuroScoring.personaRankingBonus(hour, vector(), FlowPersona.DEEP_DIVER)
        assertThat(diverHour).isEqualTo(NeuroScoring.PERSONA_DEEP_DIVER_DURATION_MAX_BONUS)
        assertThat(diverHour).isGreaterThan(bingerHour)
        assertThat(NeuroScoring.personaRankingBonus(short, vector(), FlowPersona.DEEP_DIVER)).isEqualTo(0.0)
    }

    @Test
    fun `scholar favors complexity`() {
        val high = NeuroScoring.personaRankingBonus(video("a"), vector(complexity = 1.0), FlowPersona.SCHOLAR)
        val mid = NeuroScoring.personaRankingBonus(video("a"), vector(complexity = 0.5), FlowPersona.SCHOLAR)
        val low = NeuroScoring.personaRankingBonus(video("a"), vector(complexity = 0.0), FlowPersona.SCHOLAR)
        assertThat(high).isEqualTo(NeuroScoring.PERSONA_SCHOLAR_COMPLEXITY_BONUS)
        assertThat(high).isGreaterThan(mid)
        assertThat(mid).isGreaterThan(low)
        assertThat(low).isEqualTo(0.0)
    }

    @Test
    fun `skimmer favors short videos`() {
        val short = NeuroScoring.personaRankingBonus(video("s", duration = 300), vector(), FlowPersona.SKIMMER)
        val medium = NeuroScoring.personaRankingBonus(video("m", duration = 600), vector(), FlowPersona.SKIMMER)
        val long = NeuroScoring.personaRankingBonus(video("l", duration = 1800), vector(), FlowPersona.SKIMMER)
        assertThat(short).isEqualTo(NeuroScoring.PERSONA_SKIMMER_SHORT_MAX_BONUS)
        assertThat(short).isGreaterThan(medium)
        assertThat(medium).isGreaterThan(0.0)
        assertThat(long).isEqualTo(0.0)
    }

    @Test
    fun `night owl strengthens time context weighting within a cap`() {
        val base = 0.2
        assertThat(NeuroScoring.personaContextWeight(base, FlowPersona.NIGHT_OWL))
            .isEqualTo(base * NeuroScoring.NIGHT_OWL_CONTEXT_MULTIPLIER)
        assertThat(NeuroScoring.personaContextWeight(0.5, FlowPersona.NIGHT_OWL))
            .isEqualTo(NeuroScoring.NIGHT_OWL_CONTEXT_WEIGHT_CAP)
        for (other in FlowPersona.entries - FlowPersona.NIGHT_OWL) {
            assertThat(NeuroScoring.personaContextWeight(base, other)).isEqualTo(base)
        }
    }

    @Test
    fun `personas without an additive bonus return zero`() {
        val long = video("long", duration = 3600)
        val complex = vector(complexity = 1.0)
        for (p in listOf(FlowPersona.NIGHT_OWL, FlowPersona.SPECIALIST, FlowPersona.EXPLORER, FlowPersona.INITIATE)) {
            assertThat(NeuroScoring.personaRankingBonus(long, complex, p)).isEqualTo(0.0)
        }
    }

    @Test
    fun `persona bonus reaches scoreCandidate before multiplicative gates`() {
        val brain = UserBrain(totalInteractions = 100, globalVector = ContentVector(topics = mapOf("physics" to 0.6)))

        fun params(persona: FlowPersona) =
            ScoringParams(
                brain = brain,
                userSubs = emptySet(),
                timeContextVector = brain.globalVector,
                wPersonality = 0.4,
                wContext = 0.4,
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
        val long = video("long", duration = 3600)
        val vector = vector(complexity = 0.5)
        val diver = NeuroScoring.scoreCandidate(long, vector, params(FlowPersona.DEEP_DIVER))
        val explorer = NeuroScoring.scoreCandidate(long, vector, params(FlowPersona.EXPLORER))
        assertThat(diver).isGreaterThan(explorer)

        val short = video("short", duration = 300)
        val skimmer = NeuroScoring.scoreCandidate(short, vector, params(FlowPersona.SKIMMER))
        val explorerShort = NeuroScoring.scoreCandidate(short, vector, params(FlowPersona.EXPLORER))
        assertThat(skimmer).isGreaterThan(explorerShort)
    }
}
