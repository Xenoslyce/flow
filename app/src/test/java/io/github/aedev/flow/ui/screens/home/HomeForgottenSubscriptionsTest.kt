package io.github.aedev.flow.ui.screens.home

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.FeedExclusions
import org.junit.Test

class HomeForgottenSubscriptionsTest {
    private fun video(
        id: String,
        channelId: String,
        timestamp: Long,
        isLive: Boolean = false,
        isShort: Boolean = false,
    ) = Video(
        id = id,
        title = "Title $id",
        channelName = "Channel $channelId",
        channelId = channelId,
        thumbnailUrl = "",
        duration = 600,
        viewCount = 1_000L,
        uploadDate = "1 day ago",
        timestamp = timestamp,
        isLive = isLive,
        isShort = isShort,
    )

    @Test
    fun `picks one old upload from each followed channel missing from Home`() {
        val current = video("current", "UCa", timestamp = 100L)
        val stored =
            listOf(
                video("a-old", "UCa", timestamp = 50L),
                video("b-old", "UCb", timestamp = 10L),
                video("b-new", "UCb", timestamp = 40L),
                video("c-old", "UCc", timestamp = 30L),
                video("d-old", "UCd", timestamp = 20L),
            )
        val watched = setOf("b-new")

        val picks = forgottenSubscriptionPicks(stored, listOf(current), watched, FeedExclusions.NONE)

        assertThat(picks.map { it.id }).containsExactly("b-old", "d-old", "c-old").inOrder()
        assertThat(forgottenSubscriptionPicks(stored, listOf(current), watched, FeedExclusions.NONE, max = 2).map { it.id })
            .containsExactly("b-old", "d-old")
            .inOrder()
    }

    @Test
    fun `ignores watched hidden unavailable and already-on-Home uploads`() {
        val current = video("current", "UCa", timestamp = 100L)
        val rows =
            listOf(
                video("watched", "UCb", timestamp = 1L),
                video("hidden", "UCc", timestamp = 2L),
                video("live", "UCd", timestamp = 3L, isLive = true),
                video("short", "UCe", timestamp = 4L, isShort = true),
                video("current-dup", "UCa", timestamp = 5L),
                video("good", "UCf", timestamp = 6L),
            )
        val exclusions = FeedExclusions(blockedChannelIds = setOf("UCc"))

        val picks = forgottenSubscriptionPicks(rows, listOf(current), setOf("watched", "current-dup"), exclusions)

        assertThat(picks.map { it.id }).containsExactly("good")
        assertThat(forgottenSubscriptionPicks(emptyList(), listOf(current), emptySet(), FeedExclusions.NONE)).isEmpty()
    }

    @Test
    fun `Home rows place the shelf after Continue Watching and before Shorts`() {
        val rows =
            homeFeedRows(
                videos = listOf(video("1", "UCa", 1L), video("2", "UCa", 2L)),
                columns = 2,
                showContinueWatching = true,
                showShorts = true,
                showForgottenSubscriptions = true,
            )

        assertThat(rows.map { it.key })
            .containsExactly("1", "2", "continue_watching_shelf", "forgotten_subscriptions_shelf", "shorts_shelf")
            .inOrder()
    }

    @Test
    fun `held Home feed settles its forgotten shelf without watched or on-screen channels`() {
        val cached = video("cached", "UCa", 100L)
        val pendingVideo = video("new", "UCb", 200L)
        val forgottenCachedChannel = video("old-a", "UCa", 10L)
        val forgottenWatched = video("old-c", "UCc", 20L)
        val forgottenGood = video("old-d", "UCd", 30L)
        val state =
            HomeUiState(
                videos = listOf(cached),
                pendingFeed =
                    HomePendingFeed(
                        videos = listOf(pendingVideo),
                        shorts = emptyList(),
                        origins = emptyMap(),
                        forgottenSubscriptions = listOf(forgottenCachedChannel, forgottenWatched, forgottenGood),
                    ),
            )

        val settled =
            state.withSettledPendingFeed(
                cachedIds = setOf(cached.id),
                watchedIds = setOf(forgottenWatched.id),
                append = true,
            )

        assertThat(settled.videos.map { it.id }).containsExactly("cached", "new").inOrder()
        assertThat(settled.forgottenSubscriptions.map { it.id }).containsExactly("old-d")
        assertThat(settled.pendingFeed).isNull()
    }
}
