package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * ULTRA-063(d): when the language vote switches the profile, vectors cached under the old
 * profile's stop words must be dropped. "los" is a topic under English extraction and a
 * stop word under Spanish, so a cached vector keeps teaching it after the switch (bug)
 * while a cleared cache re-extracts without it.
 */
class NeuroLanguageSwitchCacheTest {
    private fun storage() =
        mockk<NeuroStorage>(relaxed = true) {
            coEvery { load() } returns UserBrain()
            coEvery { save(any()) } returns Unit
        }

    private fun engine() =
        FlowNeuroEngine(
            mockk(relaxed = true),
            storage(),
            mockk<NeuroContentStore>(relaxed = true) { every { topicsFor(any()) } returns null },
            learningPaused = { false },
        )

    private fun video(
        id: String,
        title: String,
    ) = Video(id, title, "Channel", "ch-$id", "", 600, 1L, uploadDate = "")

    @Test
    fun `cached stop-word sensitive vector is dropped on language switch`() =
        runBlocking {
            val engine = engine()
            // Mostly-English title (detects as English, so "los" survives extraction) with
            // one Spanish stop word embedded as the probe token.
            val probe = video("v-probe", "the los zorro show")
            engine.onVideoInteraction(probe, InteractionType.WATCHED, 0.9f)
            val before = engine.getBrainSnapshot().topicEvidence["los"]?.watchSignals ?: 0
            assertThat(before).isEqualTo(1)

            // Drive the 200-vote window to a confident Spanish leader.
            repeat(220) { i ->
                engine.onVideoInteraction(
                    video("es-$i", "el perro y el gato en la casa de la playa"),
                    InteractionType.WATCHED,
                    0.9f,
                )
            }
            assertThat(engine.getBrainSnapshot().languageProfile).isEqualTo("es")

            engine.onVideoInteraction(probe, InteractionType.WATCHED, 0.9f)
            val after = engine.getBrainSnapshot().topicEvidence["los"]?.watchSignals ?: 0
            engine.shutdown()
            assertThat(after).isEqualTo(before)
        }
}
