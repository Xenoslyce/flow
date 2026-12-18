package io.github.aedev.flow.ui.screens.home

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.ContentVector
import io.github.aedev.flow.data.recommendation.UserBrain
import io.github.aedev.flow.data.recommendation.eval.NeuroLearningBenchmark
import io.github.aedev.flow.player.PlayerRelatedVideosPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** ULTRA-070: catalog-only metadata rows are non-playable and never surface as suggestions. */
class CatalogOnlyEligibilityTest {
    private val now = 1_800_000_000_000L

    private fun video(
        id: String,
        title: String = "video $id",
        duration: Int = 600,
        isShort: Boolean = false,
        isCatalogOnly: Boolean = false,
    ) = Video(
        id = id,
        title = title,
        channelName = "Channel $id",
        channelId = "ch-$id",
        thumbnailUrl = "",
        duration = duration,
        viewCount = 10_000L,
        uploadDate = "2 weeks ago",
        timestamp = now - 3_600_000L,
        isShort = isShort,
        isCatalogOnly = isCatalogOnly,
    )

    @Test
    fun `catalog-only flag defaults playable and marks rows non-playable`() {
        val normal = video("normal")
        val catalog = video("catalog", isCatalogOnly = true)

        assertThat(normal.isPlayable).isTrue()
        assertThat(catalog.isPlayable).isFalse()
        assertThat(catalog.copy(isCatalogOnly = false).isPlayable).isTrue()
    }

    @Test
    fun `home pools and shorts exclude catalog-only rows`() {
        val playable = video("long")
        val playableZeroLength = video("zero", duration = 0)
        val short = video("short", duration = 20, isShort = true)
        val catalog = video("catalog", isCatalogOnly = true)
        val catalogZeroLength = video("catalog-zero", duration = 0, isCatalogOnly = true)
        val catalogShort = video("catalog-short", duration = 20, isShort = true, isCatalogOnly = true)
        val all = listOf(playable, playableZeroLength, short, catalog, catalogZeroLength, catalogShort)

        assertThat(all.filterValid().map { it.id }).containsExactly("long")
        assertThat(all.storedSubscriptionVideos(now).map { it.id }).containsExactly("long")
        assertThat(all.storedSubscriptionReels(now).map { it.id }).containsExactly("short")
        assertThat(all.extractShorts().map { it.id }).containsExactly("short")
        assertThat(all.channelsMissingLengths(now)).containsExactly("ch-zero")
        assertThat(
            listOf(
                GraphCandidate(catalog, "seed", 1.0, 0, "misc", 1),
                GraphCandidate(playable, "seed", 1.0, 0, "misc", 1),
            ).filterValidGraph().map { it.video.id },
        ).containsExactly("long")
    }

    @Test
    fun `related selection and shadow eligibility reject catalog-only rows`() {
        val playable = video("long")
        val short = video("short", duration = 20, isShort = true)
        val catalog = video("catalog", isCatalogOnly = true)
        val catalogShort = video("catalog-short", duration = 20, isShort = true, isCatalogOnly = true)

        val sanitized =
            PlayerRelatedVideosPolicy.sanitize(
                "playing",
                listOf(playable, short, catalog, catalogShort),
                shortsEnabled = true,
            )
        assertThat(sanitized.map { it.id }).containsExactly("long", "short").inOrder()
        assertThat(
            PlayerRelatedVideosPolicy.sanitize("playing", listOf(catalog), shortsEnabled = true),
        ).isEmpty()
        assertThat(
            PlayerRelatedVideosPolicy.select(
                videoId = "playing",
                primary = listOf(catalog),
                fallback = listOf(catalogShort),
                current = emptyList(),
            ),
        ).isEmpty()

        assertThat(HomeShadowComparison.isPlayableNow(playable)).isTrue()
        assertThat(HomeShadowComparison.isPlayableNow(catalog)).isFalse()
    }

    @Test
    fun `engine rank excludes catalog-only candidates before scoring`() =
        runBlocking<Unit> {
            val engine =
                NeuroLearningBenchmark.engine(
                    UserBrain(
                        totalInteractions = 200,
                        globalVector = ContentVector(topics = mapOf("python" to 0.8)),
                    ),
                )
            val catalog = video("catalog-rank", title = "python tutorial", isCatalogOnly = true)
            val playable = video("playable-rank", title = "python tutorial")

            val ranked = engine.rank(listOf(catalog, playable), emptySet())
            engine.shutdown()

            assertThat(ranked.map { it.id }).containsExactly("playable-rank")
        }
}
