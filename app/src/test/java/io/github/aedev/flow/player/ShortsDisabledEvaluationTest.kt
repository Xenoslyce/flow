package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.ui.screens.home.filterValid
import org.junit.Test

/** V05: with Shorts disabled, a Shorts-only pool underfills and no Short is injected. */
class ShortsDisabledEvaluationTest {
    private fun video(
        id: String,
        isShort: Boolean,
    ) = Video(
        id = id,
        title = "video $id",
        channelName = "Channel $id",
        channelId = "ch-$id",
        thumbnailUrl = "",
        duration = 20,
        viewCount = 10L,
        uploadDate = "",
        isShort = isShort,
    )

    @Test
    fun `related sanitize leaves a shorts-only pool empty when shorts are disabled`() {
        val shorts = listOf(video("short-1", true), video("short-2", true), video("short-3", true))

        val sanitized = PlayerRelatedVideosPolicy.sanitize("playing", shorts, shortsEnabled = false)

        assertThat(sanitized).isEmpty()
    }

    @Test
    fun `related select does not fall back to shorts when shorts are disabled`() {
        val shorts = listOf(video("short-1", true), video("short-2", true))

        val selected =
            PlayerRelatedVideosPolicy.select(
                videoId = "playing",
                primary = shorts,
                fallback = shorts,
                current = shortOnlyCurrent(),
                shortsEnabled = false,
            )

        assertThat(selected).isEmpty()
    }

    private fun shortOnlyCurrent() = listOf(video("current-short", true))

    @Test
    fun `mixed related inventory keeps the non-short when shorts are disabled`() {
        val long = video("long-1", false).copy(duration = 600)
        val mixed = listOf(video("short-1", true), long)

        val sanitized = PlayerRelatedVideosPolicy.sanitize("playing", mixed, shortsEnabled = false)

        assertThat(sanitized.map { it.id }).containsExactly("long-1")
    }

    @Test
    fun `home refill and late-merge validity filter drops shorts and underfills`() {
        val shorts = listOf(video("short-1", true), video("short-2", true))
        val long = video("long-1", false).copy(duration = 600)

        assertThat(shorts.filterValid()).isEmpty()
        assertThat((shorts + long).filterValid().map { it.id }).containsExactly("long-1")
    }
}
