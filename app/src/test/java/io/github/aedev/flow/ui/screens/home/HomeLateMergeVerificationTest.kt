package io.github.aedev.flow.ui.screens.home

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.data.local.HomeFeedCacheRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.SubscriptionRepository
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.ChannelMemoryRepository
import io.github.aedev.flow.data.recommendation.FeedExclusions
import io.github.aedev.flow.data.recommendation.FlowNeuroEngine
import io.github.aedev.flow.data.recommendation.NeighbourChannelsRepository
import io.github.aedev.flow.data.subscriptions.HomeSubscriptionUploads
import io.github.aedev.flow.data.subscriptions.SubscriptionFeedRepository
import io.github.aedev.flow.utils.PerformanceDispatcher
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Offline deterministic verification for the real Home late-merge boundaries (#59). */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeLateMergeVerificationTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private lateinit var subscriptionRepository: SubscriptionRepository
    private lateinit var playerPreferences: PlayerPreferences
    private lateinit var subscriptionFeedRepository: SubscriptionFeedRepository
    private lateinit var homeSubscriptionUploads: HomeSubscriptionUploads
    private lateinit var channelMemory: ChannelMemoryRepository
    private lateinit var neighbourChannels: NeighbourChannelsRepository
    private lateinit var feedSources: HomeFeedSources
    private lateinit var persistentHomeFeedCache: HomeFeedCacheRepository
    private lateinit var session: HomeFeedSession

    @Before
    fun setUp() {
        HomeFeedCache.clear()
        mockkObject(PerformanceDispatcher)
        every { PerformanceDispatcher.networkIO } returns dispatcher
        every { PerformanceDispatcher.diskIO } returns dispatcher

        mockkObject(FlowNeuroEngine.Companion)
        coEvery { FlowNeuroEngine.feedExclusions() } returns FeedExclusions.NONE
        coEvery { FlowNeuroEngine.onChannelUploadsObserved(any()) } just Runs
        coEvery { FlowNeuroEngine.getBrainSnapshot() } returns
            io.github.aedev.flow.data.recommendation
                .UserBrain(totalInteractions = 100)
        coEvery { FlowNeuroEngine.rank(any(), any(), any(), any()) } answers { firstArg() }
        coEvery { FlowNeuroEngine.recordFeedImpressions(any()) } just Runs

        subscriptionRepository = mockk(relaxed = true)
        playerPreferences = mockk(relaxed = true)
        subscriptionFeedRepository = mockk(relaxed = true)
        homeSubscriptionUploads = mockk(relaxed = true)
        channelMemory = mockk(relaxed = true)
        neighbourChannels = mockk(relaxed = true)
        feedSources = mockk(relaxed = true)
        persistentHomeFeedCache = mockk(relaxed = true)

        every { playerPreferences.homeSubscriptionsEnabled } returns MutableStateFlow(true)
        coEvery { subscriptionRepository.getAllSubscriptionIds() } returns setOf("UCa", "UCb", "UCc", "UCd", "UCe", "UCf")
        coEvery { subscriptionRepository.getAllSubscriptions() } returns
            flowOf(
                listOf(
                    ChannelSubscription("UCa", "Channel A", ""),
                    ChannelSubscription("UCb", "Channel B", ""),
                    ChannelSubscription("UCc", "Channel C", ""),
                    ChannelSubscription("UCd", "Channel D", ""),
                    ChannelSubscription("UCe", "Channel E", ""),
                    ChannelSubscription("UCf", "Channel F", ""),
                ),
            )
        coEvery { subscriptionFeedRepository.mergeChannelTabUploads(any()) } just Runs
        coEvery { persistentHomeFeedCache.saveLastFeed(any(), any()) } just Runs
        coEvery { persistentHomeFeedCache.saveReserve(any(), any()) } just Runs

        session =
            HomeFeedSession(
                subscriptionRepository = subscriptionRepository,
                playerPreferences = playerPreferences,
                searchPages = HomeSearchPages({ _, _ -> Result.success(emptyList<Video>() to null) }),
            )
    }

    @After
    fun tearDown() {
        HomeFeedCache.clear()
        unmockkAll()
    }

    private fun video(
        id: String,
        channelId: String = "c-$id",
        ageMs: Long = hour,
        duration: Int = 600,
        isShort: Boolean = false,
        isLive: Boolean = false,
        isCatalogOnly: Boolean = false,
    ) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel $channelId",
        channelId = channelId,
        thumbnailUrl = "",
        duration = duration,
        viewCount = 1_000L,
        uploadDate = "1 hour ago",
        timestamp = now - ageMs,
        isShort = isShort,
        isLive = isLive,
        isCatalogOnly = isCatalogOnly,
    )

    private fun lateMerges(scope: CoroutineScope) =
        HomeLateMerges(
            scope = scope,
            session = session,
            subscriptionRepository = subscriptionRepository,
            subscriptionFeedRepository = subscriptionFeedRepository,
            homeSubscriptionUploads = homeSubscriptionUploads,
            channelMemory = channelMemory,
            neighbourChannels = neighbourChannels,
            feedSources = feedSources,
            persistentHomeFeedCache = persistentHomeFeedCache,
        )

    @Test
    fun `late uploads deduplicate identities and reject catalog-only short and zero-length rows`() =
        runTest(dispatcher) {
            val feed = (0 until 12).map { video("f$it") }
            val priorOrigins =
                mapOf(
                    "f0" to HomeCardOrigin.related("seed-old"),
                    "f5" to HomeCardOrigin.search("q-old"),
                )
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            val uploads =
                listOf(
                    video("f2"),
                    video("new-a", channelId = "UCa"),
                    video("new-a", channelId = "UCa"),
                    video("new-b", channelId = "UCb"),
                    video("catalog", channelId = "UCc", isCatalogOnly = true),
                    video("short", channelId = "UCd", isShort = true),
                    video("zero", channelId = "UCe", duration = 0),
                    video("live", channelId = "UCf", duration = 0, isLive = true),
                )
            coEvery { homeSubscriptionUploads.fetch(any(), any(), any(), any()) } returns uploads
            val candidatesSlot = slot<List<Video>>()
            coEvery { FlowNeuroEngine.rank(capture(candidatesSlot), any(), any(), any()) } answers { firstArg() }

            lateMerges(this).startSubscriptionTopUp(setOf("UCa", "UCb", "UCc", "UCd", "UCe", "UCf"), feed)
            advanceUntilIdle()

            val state = session.uiState.value
            val ids = state.videos.map { it.id }
            assertThat(ids.take(6)).containsExactlyElementsIn(feed.take(6).map { it.id }).inOrder()
            assertThat(ids.drop(6))
                .containsExactly("f6", "f7", "new-a", "f8", "f9", "new-b", "f10", "f11", "live")
                .inOrder()
            assertThat(ids.filter { it.startsWith("f") }).containsExactlyElementsIn(feed.map { it.id }).inOrder()
            assertThat(ids.count { it == "new-a" }).isEqualTo(1)
            assertThat(ids).containsNoneOf("catalog", "short", "zero")

            assertThat(state.origins.keys).containsExactly("f0", "f5", "new-a", "new-b", "live")
            assertThat(state.origins["f0"]).isEqualTo(priorOrigins["f0"])
            assertThat(state.origins["f5"]).isEqualTo(priorOrigins["f5"])
            assertThat(state.origins.keys).containsNoneOf("f2", "catalog", "short", "zero")
            assertThat(state.origins["new-a"]).isEqualTo(HomeCardOrigin.subscription)
            assertThat(state.origins["new-b"]).isEqualTo(HomeCardOrigin.subscription)
            assertThat(state.origins["live"]).isEqualTo(HomeCardOrigin.subscription)
            assertThat(HomeFeedCache.videos.map { it.id }).isEqualTo(ids)

            val candidates = candidatesSlot.captured.map { it.id }
            assertThat(candidates).containsNoneOf("f2", "catalog", "short", "zero")
            assertThat(candidates).containsAtLeast("new-a", "new-b", "live")

            val saved = slot<List<Video>>()
            coVerify(exactly = 1) { persistentHomeFeedCache.saveLastFeed(capture(saved), any()) }
            assertThat(saved.captured.map { it.id }).isEqualTo(ids)
            coVerify(exactly = 1) { subscriptionFeedRepository.mergeChannelTabUploads(uploads) }
            coVerify(exactly = 1) { FlowNeuroEngine.onChannelUploadsObserved(uploads) }
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `cancel store refreshes drops a stale top-up before it can merge or persist`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            val gate = CompletableDeferred<List<Video>>()
            coEvery { homeSubscriptionUploads.fetch(any(), any(), any(), any()) } coAnswers { gate.await() }

            val merges = lateMerges(this)
            merges.startSubscriptionTopUp(setOf("UCa"), feed)
            runCurrent()

            merges.cancelStoreRefreshes()
            gate.complete(listOf(video("late", channelId = "UCa")))
            advanceUntilIdle()

            assertThat(
                session.uiState.value.videos
                    .map { it.id },
            ).containsExactlyElementsIn(feed.map { it.id }).inOrder()
            assertThat(session.uiState.value.origins).isEqualTo(priorOrigins)
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { FlowNeuroEngine.rank(any(), any(), any(), any()) }
            coVerify(exactly = 0) { subscriptionFeedRepository.mergeChannelTabUploads(any()) }
            coVerify(exactly = 0) { persistentHomeFeedCache.saveLastFeed(any(), any()) }
        }

    @Test
    fun `a late merge that finishes during reload is ignored without touching the settled state`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isLoading = true, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            val uploads = listOf(video("late", channelId = "UCa"))
            coEvery { homeSubscriptionUploads.fetch(any(), any(), any(), any()) } returns uploads

            lateMerges(this).startSubscriptionTopUp(setOf("UCa"), feed)
            advanceUntilIdle()

            assertThat(session.uiState.value.videos).isEqualTo(feed)
            assertThat(session.uiState.value.origins).isEqualTo(priorOrigins)
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { persistentHomeFeedCache.saveLastFeed(any(), any()) }
            coVerify(exactly = 1) { subscriptionFeedRepository.mergeChannelTabUploads(uploads) }
        }

    @Test
    fun `a late merge into an empty feed settles nothing and records nothing`() =
        runTest(dispatcher) {
            session.uiState.value = HomeUiState(videos = emptyList(), isFlowFeed = true)
            coEvery { homeSubscriptionUploads.fetch(any(), any(), any(), any()) } returns
                listOf(video("late", channelId = "UCa"))

            lateMerges(this).startSubscriptionTopUp(setOf("UCa"), emptyList())
            advanceUntilIdle()

            assertThat(session.uiState.value.videos).isEmpty()
            assertThat(session.uiState.value.origins).isEmpty()
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { persistentHomeFeedCache.saveLastFeed(any(), any()) }
        }

    @Test
    fun `a late upload dropped by channel proximity gets no attribution and admitted card keeps prior origins`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            val uploads =
                listOf(
                    video("jack2", channelId = "c-f6"),
                    video("other", channelId = "UCa"),
                )
            coEvery { homeSubscriptionUploads.fetch(any(), any(), any(), any()) } returns uploads
            val saved = slot<List<Video>>()
            coEvery { persistentHomeFeedCache.saveLastFeed(capture(saved), any()) } just Runs

            lateMerges(this).startSubscriptionTopUp(setOf("UCa"), feed)
            advanceUntilIdle()

            val state = session.uiState.value
            val ids = state.videos.map { it.id }
            assertThat(ids.take(8)).containsExactlyElementsIn(feed.map { it.id }).inOrder()
            assertThat(ids.drop(8)).containsExactly("other")
            assertThat(ids).doesNotContain("jack2")
            assertThat(state.origins.keys).containsExactly("f0", "other")
            assertThat(state.origins["f0"]).isEqualTo(priorOrigins["f0"])
            assertThat(state.origins["jack2"]).isNull()
            assertThat(state.origins["other"]).isEqualTo(HomeCardOrigin.subscription)
            assertThat(saved.captured.map { it.id }).doesNotContain("jack2")
            assertThat(saved.captured.map { it.id }).contains("other")
        }

    @Test
    fun `channel memory refresh drops duplicates catalog-only and over-quota rows below the viewport`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            session.channelMemoryQuota = 2
            coEvery { channelMemory.refresh(any()) } returns
                listOf(
                    video("f3"),
                    video("mem-a", channelId = "UCa"),
                    video("mem-a2", channelId = "UCa"),
                    video("mem-b", channelId = "UCb"),
                    video("mem-c", channelId = "UCc"),
                    video("catalog", channelId = "UCd", isCatalogOnly = true),
                )

            lateMerges(this).startChannelMemoryRefresh(setOf("UCa"))
            advanceUntilIdle()

            val state = session.uiState.value
            val ids = state.videos.map { it.id }
            assertThat(ids.take(8)).containsExactlyElementsIn(feed.map { it.id }).inOrder()
            assertThat(ids.drop(8)).containsExactly("mem-a", "mem-b").inOrder()
            assertThat(ids.count { it == "f3" }).isEqualTo(1)
            assertThat(ids).doesNotContain("mem-a2")
            assertThat(ids).doesNotContain("catalog")
            assertThat(state.origins.keys).containsExactly("f0", "mem-a", "mem-b")
            assertThat(state.origins["f0"]).isEqualTo(priorOrigins["f0"])
            assertThat(state.origins["mem-a"]).isEqualTo(HomeCardOrigin.channelMemory)
            assertThat(state.origins["mem-b"]).isEqualTo(HomeCardOrigin.channelMemory)
            assertThat(state.origins.keys).containsNoneOf("mem-a2", "mem-c", "catalog", "f3")
            assertThat(HomeFeedCache.videos.map { it.id }).isEqualTo(ids)
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `an all-rejected subscription top-up leaves origins cache and persistence untouched`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins =
                mapOf(
                    "f0" to HomeCardOrigin.related("seed-old"),
                    "f1" to HomeCardOrigin.search("q-old"),
                )
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.watchedVideoIds.value = setOf("watched")
            session.lastVisibleVideoIndex = 3
            val uploads =
                listOf(
                    video("f2"),
                    video("watched", channelId = "UCa"),
                    video("catalog", channelId = "UCb", isCatalogOnly = true),
                    video("short", channelId = "UCc", isShort = true),
                    video("zero", channelId = "UCd", duration = 0),
                )
            coEvery { homeSubscriptionUploads.fetch(any(), any(), any(), any()) } returns uploads

            lateMerges(this).startSubscriptionTopUp(setOf("UCa", "UCb", "UCc", "UCd"), feed)
            advanceUntilIdle()

            assertThat(session.uiState.value.videos).isEqualTo(feed)
            assertThat(session.uiState.value.origins).isEqualTo(priorOrigins)
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { persistentHomeFeedCache.saveLastFeed(any(), any()) }
            coVerify(exactly = 1) { subscriptionFeedRepository.mergeChannelTabUploads(uploads) }
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `an all-rejected channel memory batch leaves origins and cache untouched`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.watchedVideoIds.value = setOf("watched")
            session.lastVisibleVideoIndex = 3
            session.channelMemoryQuota = 2
            coEvery { channelMemory.refresh(any()) } returns
                listOf(
                    video("f2"),
                    video("watched", channelId = "UCa"),
                    video("catalog", channelId = "UCb", isCatalogOnly = true),
                    video("short", channelId = "UCc", isShort = true),
                    video("zero", channelId = "UCd", duration = 0),
                )

            lateMerges(this).startChannelMemoryRefresh(setOf("UCa"))
            advanceUntilIdle()

            assertThat(session.uiState.value.videos).isEqualTo(feed)
            assertThat(session.uiState.value.origins).isEqualTo(priorOrigins)
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `zero channel memory quota drops a valid batch without attribution`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            session.channelMemoryQuota = 0
            coEvery { channelMemory.refresh(any()) } returns listOf(video("mem-a", channelId = "UCa"))

            lateMerges(this).startChannelMemoryRefresh(setOf("UCa"))
            advanceUntilIdle()

            assertThat(session.uiState.value.videos).isEqualTo(feed)
            assertThat(session.uiState.value.origins).isEqualTo(priorOrigins)
            assertThat(session.uiState.value.origins.keys).doesNotContain("mem-a")
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `cancel store refreshes drops a stale channel memory refresh before merge`() =
        runTest(dispatcher) {
            val feed = (0 until 8).map { video("f$it") }
            val priorOrigins = mapOf("f0" to HomeCardOrigin.related("seed-old"))
            session.uiState.value = HomeUiState(videos = feed, origins = priorOrigins, isFlowFeed = true)
            session.lastVisibleVideoIndex = 3
            session.channelMemoryQuota = 2
            val gate = CompletableDeferred<List<Video>>()
            coEvery { channelMemory.refresh(any()) } coAnswers { gate.await() }

            val merges = lateMerges(this)
            merges.startChannelMemoryRefresh(setOf("UCa"))
            runCurrent()

            merges.cancelStoreRefreshes()
            gate.complete(listOf(video("mem-a", channelId = "UCa")))
            advanceUntilIdle()

            assertThat(session.uiState.value.videos).isEqualTo(feed)
            assertThat(session.uiState.value.origins).isEqualTo(priorOrigins)
            assertThat(HomeFeedCache.videos).isEmpty()
            coVerify(exactly = 0) { FlowNeuroEngine.rank(any(), any(), any(), any()) }
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }
}
