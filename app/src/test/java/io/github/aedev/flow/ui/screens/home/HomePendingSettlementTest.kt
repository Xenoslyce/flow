package io.github.aedev.flow.ui.screens.home

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test

/** Settlement matrix for held Home feeds: displayed order, provenance and no-op boundaries. */
class HomePendingSettlementTest {
    private fun video(
        id: String,
        copy: String = "default",
        channelId: String = "ch-$id",
    ) = Video(
        id = id,
        title = "$id:$copy",
        channelName = "Channel $id",
        channelId = channelId,
        thumbnailUrl = "",
        duration = 600,
        viewCount = 1_000L,
        uploadDate = "1 day ago",
        timestamp = 1_000_000L,
    )

    private fun pending(
        videos: List<Video>,
        origins: Map<String, HomeCardOrigin>,
        shorts: List<Video> = emptyList(),
    ) = HomePendingFeed(videos = videos, shorts = shorts, origins = origins)

    @Test
    fun `append keeps the prior on-screen copy and prior origin for duplicate ids`() {
        val priorDup = video("dup", "prior", channelId = "ch-prior")
        val pendingDup = video("dup", "pending", channelId = "ch-pending")
        val newShorts = listOf(video("short", "new"))
        val state =
            HomeUiState(
                videos = listOf(priorDup, video("prior-only")),
                origins =
                    mapOf(
                        "dup" to HomeCardOrigin.channelMemory,
                        "prior-only" to HomeCardOrigin.related("seed"),
                    ),
                pendingFeed =
                    pending(
                        videos = listOf(pendingDup, video("pending-only")),
                        origins =
                            mapOf(
                                "dup" to HomeCardOrigin.search("pending query"),
                                "pending-only" to HomeCardOrigin.subscription,
                            ),
                        shorts = newShorts,
                    ),
            )

        val settled = state.withSettledPendingFeed(cachedIds = emptySet(), watchedIds = emptySet(), append = true)

        assertThat(settled.videos.map { it.id }).containsExactly("dup", "prior-only", "pending-only").inOrder()
        assertThat(settled.videos.first()).isEqualTo(priorDup)
        assertThat(settled.origins["dup"]).isEqualTo(HomeCardOrigin.channelMemory)
        assertThat(settled.origins["prior-only"]).isEqualTo(HomeCardOrigin.related("seed"))
        assertThat(settled.origins["pending-only"]).isEqualTo(HomeCardOrigin.subscription)
        assertThat(settled.shorts).isEqualTo(newShorts)
        assertThat(settled.pendingFeed).isNull()
    }

    @Test
    fun `apply keeps the pending copy and pending origin for duplicate ids`() {
        val priorDup = video("dup", "prior", channelId = "ch-prior")
        val pendingDup = video("dup", "pending", channelId = "ch-pending")
        val state =
            HomeUiState(
                videos = listOf(priorDup, video("prior-only")),
                origins =
                    mapOf(
                        "dup" to HomeCardOrigin.channelMemory,
                        "prior-only" to HomeCardOrigin.related("seed"),
                    ),
                pendingFeed =
                    pending(
                        videos = listOf(pendingDup, video("pending-only")),
                        origins =
                            mapOf(
                                "dup" to HomeCardOrigin.search("pending query"),
                                "pending-only" to HomeCardOrigin.subscription,
                            ),
                    ),
            )

        val settled = state.withSettledPendingFeed(cachedIds = setOf("dup"), watchedIds = emptySet(), append = false)

        assertThat(settled.videos.map { it.id }).containsExactly("dup", "pending-only", "prior-only").inOrder()
        assertThat(settled.videos.first()).isEqualTo(pendingDup)
        assertThat(settled.origins["dup"]).isEqualTo(HomeCardOrigin.search("pending query"))
        assertThat(settled.origins["pending-only"]).isEqualTo(HomeCardOrigin.subscription)
        assertThat(settled.origins["prior-only"]).isEqualTo(HomeCardOrigin.related("seed"))
        assertThat(settled.pendingFeed).isNull()
    }

    @Test
    fun `mixed duplicate and unique cards keep the origin of each displayed winner`() {
        val state =
            HomeUiState(
                videos =
                    listOf(
                        video("a", "prior-a"),
                        video("b", "prior-b"),
                        video("c", "prior-c"),
                        video("d", "prior-d"),
                    ),
                origins =
                    mapOf(
                        "a" to HomeCardOrigin.channelMemory,
                        "b" to HomeCardOrigin.neighbour("Channel X + Channel Y"),
                        "c" to HomeCardOrigin.related("seed-c"),
                        "d" to HomeCardOrigin.search("old query"),
                    ),
                pendingFeed =
                    pending(
                        videos =
                            listOf(
                                video("a", "pending-a"),
                                video("b", "pending-b"),
                                video("e", "pending-e"),
                                video("c", "pending-c"),
                            ),
                        origins =
                            mapOf(
                                "a" to HomeCardOrigin.search("pending-a"),
                                "b" to HomeCardOrigin.subscription,
                                "c" to HomeCardOrigin.subscription,
                                "e" to HomeCardOrigin.search("pending-e"),
                            ),
                    ),
            )

        val settled = state.withSettledPendingFeed(cachedIds = emptySet(), watchedIds = emptySet(), append = true)

        assertThat(settled.videos.map { it.id }).containsExactly("a", "b", "c", "d", "e").inOrder()
        assertThat(settled.videos.map { it.title })
            .containsExactly("a:prior-a", "b:prior-b", "c:prior-c", "d:prior-d", "e:pending-e")
            .inOrder()
        assertThat(settled.origins)
            .containsExactly(
                "a",
                HomeCardOrigin.channelMemory,
                "b",
                HomeCardOrigin.neighbour("Channel X + Channel Y"),
                "c",
                HomeCardOrigin.related("seed-c"),
                "d",
                HomeCardOrigin.search("old query"),
                "e",
                HomeCardOrigin.search("pending-e"),
            )
    }

    @Test
    fun `pending origin fills a displayed duplicate only when there is no prior origin to preserve`() {
        val state =
            HomeUiState(
                videos = listOf(video("dup"), video("keep")),
                origins =
                    mapOf(
                        "keep" to HomeCardOrigin.subscription,
                        "stale" to HomeCardOrigin.related("stale seed"),
                    ),
                pendingFeed =
                    pending(
                        videos = listOf(video("dup"), video("new-only"), video("stale", "fresh")),
                        origins =
                            mapOf(
                                "dup" to HomeCardOrigin.search("q-dup"),
                                "new-only" to HomeCardOrigin.channelMemory,
                                "stale" to HomeCardOrigin.search("q-new"),
                            ),
                    ),
            )

        val settled = state.withSettledPendingFeed(cachedIds = emptySet(), watchedIds = emptySet(), append = true)

        assertThat(settled.videos.map { it.id }).containsExactly("dup", "keep", "new-only", "stale").inOrder()
        assertThat(settled.origins["dup"]).isEqualTo(HomeCardOrigin.search("q-dup"))
        assertThat(settled.origins["keep"]).isEqualTo(HomeCardOrigin.subscription)
        assertThat(settled.origins["new-only"]).isEqualTo(HomeCardOrigin.channelMemory)
        // A stale map entry for a card no longer on screen must not override the pending displayed card.
        assertThat(settled.origins["stale"]).isEqualTo(HomeCardOrigin.search("q-new"))
    }

    @Test
    fun `empty pending replacement removes cached cards on apply and keeps order and origins`() {
        val cached = video("cached")
        val late = video("late")
        val newShorts = listOf(video("short"))
        val base =
            HomeUiState(
                videos = listOf(cached, late),
                origins =
                    mapOf(
                        "cached" to HomeCardOrigin.search("old cached"),
                        "late" to HomeCardOrigin.channelMemory,
                    ),
                pendingFeed = pending(emptyList(), emptyMap(), newShorts),
            )

        val applied = base.withSettledPendingFeed(cachedIds = setOf("cached"), watchedIds = emptySet(), append = false)
        assertThat(applied.videos).containsExactly(late)
        assertThat(applied.origins).isEqualTo(base.origins)
        assertThat(applied.shorts).isEqualTo(newShorts)
        assertThat(applied.pendingFeed).isNull()

        val appended = base.withSettledPendingFeed(cachedIds = setOf("cached"), watchedIds = emptySet(), append = true)
        assertThat(appended.videos).containsExactly(cached, late).inOrder()
        assertThat(appended.origins).isEqualTo(base.origins)
        assertThat(appended.shorts).isEqualTo(newShorts)
        assertThat(appended.pendingFeed).isNull()
    }

    @Test
    fun `empty on-screen feed takes the pending order and origins on both settle paths`() {
        val pendingVideos = listOf(video("n1"), video("n2"))
        val pendingOrigins =
            mapOf(
                "n1" to HomeCardOrigin.search("q"),
                "n2" to HomeCardOrigin.related("seed"),
            )
        val base = HomeUiState(pendingFeed = pending(pendingVideos, pendingOrigins))

        val applied = base.withSettledPendingFeed(cachedIds = emptySet(), watchedIds = emptySet(), append = false)
        val appended = base.withSettledPendingFeed(cachedIds = emptySet(), watchedIds = emptySet(), append = true)

        assertThat(applied.videos).isEqualTo(pendingVideos)
        assertThat(applied.origins).isEqualTo(pendingOrigins)
        assertThat(appended.videos).isEqualTo(pendingVideos)
        assertThat(appended.origins).isEqualTo(pendingOrigins)
    }

    @Test
    fun `settling without a held pending feed is a no-op`() {
        val state =
            HomeUiState(
                videos = listOf(video("keep")),
                origins = mapOf("keep" to HomeCardOrigin.subscription),
                pendingFeed = null,
            )

        assertThat(
            state.withSettledPendingFeed(cachedIds = setOf("keep"), watchedIds = emptySet(), append = true),
        ).isSameInstanceAs(state)
        assertThat(
            state.withSettledPendingFeed(cachedIds = setOf("keep"), watchedIds = emptySet(), append = false),
        ).isSameInstanceAs(state)
    }

    @Test
    fun `append duplicate keeps neighbour impression and channel-memory attribution`() {
        val state =
            HomeUiState(
                videos = listOf(video("neighbour-dup"), video("memory-dup")),
                origins =
                    mapOf(
                        "neighbour-dup" to HomeCardOrigin.neighbour("Channel X + Channel Y"),
                        "memory-dup" to HomeCardOrigin.channelMemory,
                    ),
                pendingFeed =
                    pending(
                        videos = listOf(video("neighbour-dup"), video("memory-dup")),
                        origins =
                            mapOf(
                                "neighbour-dup" to HomeCardOrigin.search("q1"),
                                "memory-dup" to HomeCardOrigin.search("q2"),
                            ),
                    ),
            )

        val settled = state.withSettledPendingFeed(cachedIds = emptySet(), watchedIds = emptySet(), append = true)

        assertThat(settled.origins["neighbour-dup"]).isEqualTo(HomeCardOrigin.neighbour("Channel X + Channel Y"))
        assertThat(settled.origins["neighbour-dup"]?.kind).isEqualTo(HomeCardOrigin.Kind.NEIGHBOUR)
        assertThat(settled.origins["memory-dup"]).isEqualTo(HomeCardOrigin.channelMemory)
        assertThat(settled.origins["memory-dup"]?.kind).isEqualTo(HomeCardOrigin.Kind.CHANNEL_MEMORY)
    }

    @Test
    fun `trial off and trial on pending orders settle with the same displayed-winner provenance rule`() {
        val prior = video("l0", "prior-l0")
        val offOrder =
            listOf(video("v0"), video("m0"), video("l0", "pending-l0"), video("v1"))
        val onOrder =
            listOf(video("l0", "pending-l0"), video("m0"), video("v0"), video("v1"))
        val pendingOrigins =
            mapOf(
                "v0" to HomeCardOrigin.search("fixture query"),
                "m0" to HomeCardOrigin.search("fixture query"),
                "l0" to HomeCardOrigin.search("fixture query"),
                "v1" to HomeCardOrigin.search("fixture query"),
            )

        for (pendingOrder in listOf(offOrder, onOrder)) {
            val base =
                HomeUiState(
                    videos = listOf(prior),
                    origins = mapOf("l0" to HomeCardOrigin.channelMemory),
                    pendingFeed = pending(pendingOrder, pendingOrigins),
                )

            val appended = base.withSettledPendingFeed(cachedIds = setOf("l0"), watchedIds = emptySet(), append = true)
            val expectedAppendedIds = (listOf("l0") + pendingOrder.map { it.id }).distinct()
            assertThat(appended.videos.map { it.id }).containsExactlyElementsIn(expectedAppendedIds).inOrder()
            assertThat(appended.origins["l0"]).isEqualTo(HomeCardOrigin.channelMemory)
            assertThat(appended.origins["l0"]?.kind).isEqualTo(HomeCardOrigin.Kind.CHANNEL_MEMORY)

            val applied = base.withSettledPendingFeed(cachedIds = setOf("l0"), watchedIds = emptySet(), append = false)
            assertThat(applied.videos.map { it.id }).containsExactlyElementsIn(pendingOrder.map { it.id }).inOrder()
            assertThat(applied.origins["l0"]).isEqualTo(HomeCardOrigin.search("fixture query"))
        }
    }
}
