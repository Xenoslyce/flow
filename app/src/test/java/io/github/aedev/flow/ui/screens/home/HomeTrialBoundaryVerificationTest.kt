package io.github.aedev.flow.ui.screens.home

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.data.local.HomeFeedCacheRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.SubscriptionRepository
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.ChannelMemoryRepository
import io.github.aedev.flow.data.recommendation.FeedExclusions
import io.github.aedev.flow.data.recommendation.FlowNeuroEngine
import io.github.aedev.flow.data.recommendation.FlowPersona
import io.github.aedev.flow.data.recommendation.GraphSeedInput
import io.github.aedev.flow.data.recommendation.NeighbourChannel
import io.github.aedev.flow.data.recommendation.NeighbourChannelsRepository
import io.github.aedev.flow.data.recommendation.UserBrain
import io.github.aedev.flow.data.repository.YouTubeRepository
import io.github.aedev.flow.data.subscriptions.HomeSubscriptionUploads
import io.github.aedev.flow.data.subscriptions.SubscriptionFeedRepository
import io.github.aedev.flow.ui.screens.home.chips.HomeChipFeeds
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

/** Offline deterministic verification for the opt-in coordinator trial and shadow isolation (#59). */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeTrialBoundaryVerificationTest {
    private val dispatcher = StandardTestDispatcher()
    private val wallNow = System.currentTimeMillis()
    private val hour = 3_600_000L
    private val query = "fixture query"

    private lateinit var appContext: Context
    private lateinit var repository: YouTubeRepository
    private lateinit var subscriptionRepository: SubscriptionRepository
    private lateinit var subscriptionFeedRepository: SubscriptionFeedRepository
    private lateinit var playerPreferences: PlayerPreferences
    private lateinit var feedSources: HomeFeedSources
    private lateinit var persistentHomeFeedCache: HomeFeedCacheRepository
    private lateinit var channelMemory: ChannelMemoryRepository
    private lateinit var neighbourChannels: NeighbourChannelsRepository
    private lateinit var chipFeeds: HomeChipFeeds
    private lateinit var snapshotRecorder: HomeSnapshotRecorder
    private lateinit var enricher: HomeChannelEnricher
    private lateinit var wave2: HomeWave2Discovery
    private lateinit var lateMerges: HomeLateMerges
    private lateinit var session: HomeFeedSession
    private lateinit var trialFlow: MutableStateFlow<Boolean>

    private val searchCalls = mutableListOf<Pair<String, String?>>()
    private var searchHandler: suspend (String, String?) -> Result<Pair<List<Video>, String?>> =
        { _, _ -> Result.success(emptyList<Video>() to null) }

    @Before
    fun setUp() {
        HomeFeedCache.clear()
        searchCalls.clear()
        searchHandler = { _, _ -> Result.success(emptyList<Video>() to null) }
        trialFlow = MutableStateFlow(false)

        mockkObject(PerformanceDispatcher)
        every { PerformanceDispatcher.networkIO } returns dispatcher
        every { PerformanceDispatcher.diskIO } returns dispatcher

        mockkObject(FlowNeuroEngine.Companion)
        coEvery { FlowNeuroEngine.generateDiscoveryQueries(any()) } returns listOf(query)
        coEvery { FlowNeuroEngine.selectRelatedSeeds(any(), any(), any()) } returns emptyList<String>()
        coEvery { FlowNeuroEngine.getBrainSnapshot() } returns UserBrain(totalInteractions = 100)
        every { FlowNeuroEngine.getPersona(any()) } returns FlowPersona.INITIATE
        coEvery { FlowNeuroEngine.feedExclusions() } returns FeedExclusions.NONE
        coEvery { FlowNeuroEngine.rank(any(), any(), any(), any()) } answers { firstArg() }
        coEvery { FlowNeuroEngine.shareByInterest(any()) } answers { firstArg() }
        coEvery { FlowNeuroEngine.getRecentlyShownVideoIds(any()) } returns emptySet<String>()
        coEvery { FlowNeuroEngine.reportQueryResultNovelty(any(), any()) } just Runs
        coEvery { FlowNeuroEngine.recordFeedImpressions(any()) } just Runs

        appContext = mockk(relaxed = true)
        repository = mockk(relaxed = true)
        subscriptionRepository = mockk(relaxed = true)
        subscriptionFeedRepository = mockk(relaxed = true)
        playerPreferences = mockk(relaxed = true)
        feedSources = mockk(relaxed = true)
        persistentHomeFeedCache = mockk(relaxed = true)
        channelMemory = mockk(relaxed = true)
        neighbourChannels = mockk(relaxed = true)
        chipFeeds = mockk(relaxed = true)
        snapshotRecorder = mockk(relaxed = true)
        enricher = mockk(relaxed = true)
        wave2 = mockk(relaxed = true)
        lateMerges = mockk(relaxed = true)

        every { playerPreferences.trendingRegion } returns flowOf("US")
        every { playerPreferences.homeSubscriptionsEnabled } returns MutableStateFlow(true)
        every { playerPreferences.effectiveHomeShortsShelfEnabled } returns flowOf(false)
        every { playerPreferences.homeCoordinatorTrial } returns trialFlow

        coEvery { subscriptionRepository.getAllSubscriptionIds() } returns setOf("UCsub")
        coEvery { subscriptionRepository.getAllSubscriptions() } returns
            flowOf(listOf(ChannelSubscription("UCsub", "Sub channel", "")))
        every { subscriptionFeedRepository.observeFeed(any()) } returns flowOf(emptyList<Video>())
        coEvery { channelMemory.storedUploads(any()) } returns emptyList<Video>()
        coEvery { neighbourChannels.neighbours(any(), any()) } returns emptyList<NeighbourChannel>()
        coEvery { neighbourChannels.storedUploads(any(), any()) } returns emptyList<Video>()
        coEvery { feedSources.historySeedInputs() } returns emptyList<GraphSeedInput>()
        coEvery { feedSources.longTermSeedInputs() } returns emptyList<GraphSeedInput>()
        coEvery { feedSources.fetchRelatedGraph(any(), any(), any()) } returns
            RelatedGraphFetchResult(emptyList(), emptyList(), emptyList(), emptyMap())
        coEvery { repository.enrichLikelyCollabAvatarStacks(any(), any()) } answers { firstArg() }
        coEvery { persistentHomeFeedCache.saveLastFeed(any(), any()) } just Runs
        coEvery { persistentHomeFeedCache.saveReserve(any(), any()) } just Runs
        coEvery { snapshotRecorder.isRecording() } returns false
        coEvery { enricher.enrichVisibleChannelMetadata(any()) } returns null

        session =
            HomeFeedSession(
                subscriptionRepository = subscriptionRepository,
                playerPreferences = playerPreferences,
                searchPages =
                    HomeSearchPages({ queryText, continuation ->
                        searchCalls += queryText to continuation
                        searchHandler(queryText, continuation)
                    }),
            )
    }

    @After
    fun tearDown() {
        HomeFeedCache.clear()
        unmockkAll()
    }

    private fun video(
        id: String,
        channelId: String = "ch-$id",
        duration: Int = 600,
        isMusic: Boolean = false,
        isLive: Boolean = false,
        isShort: Boolean = false,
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
        timestamp = wallNow - hour,
        isMusic = isMusic,
        isLive = isLive,
        isShort = isShort,
        isCatalogOnly = isCatalogOnly,
    )

    private fun mixedFixture() =
        listOf(
            video("v0"),
            video("m0", isMusic = true),
            video("l0", duration = 0, isLive = true),
            video("v1"),
        )

    private fun loader(scope: CoroutineScope) =
        HomeFeedLoader(
            scope = scope,
            session = session,
            appContext = appContext,
            repository = repository,
            subscriptionRepository = subscriptionRepository,
            subscriptionFeedRepository = subscriptionFeedRepository,
            playerPreferences = playerPreferences,
            feedSources = feedSources,
            persistentHomeFeedCache = persistentHomeFeedCache,
            channelMemory = channelMemory,
            neighbourChannels = neighbourChannels,
            chipFeeds = chipFeeds,
            snapshotRecorder = snapshotRecorder,
            enricher = enricher,
            wave2 = wave2,
            lateMerges = lateMerges,
            firstRound = HomeFirstRound.forHeap(false),
            onRefreshFailed = {},
        )

    @Test
    fun `trial toggle transitions reorder only the opt-in load and restore default ranking off`() =
        runTest(dispatcher) {
            val fixture = mixedFixture()
            searchHandler = { _, _ -> Result.success(fixture to null) }
            val loader = loader(this)
            val savedFeeds = mutableListOf<List<String>>()

            coEvery { persistentHomeFeedCache.saveLastFeed(any(), any()) } answers {
                savedFeeds += firstArg<List<Video>>().map { it.id }
                Unit
            }

            // Default off: the committed lane order must stay intact even though shadow diagnostics run.
            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()
            assertThat(
                session.uiState.value.videos
                    .map { it.id },
            ).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(HomeFeedCache.videos.map { it.id }).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(savedFeeds.last()).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(session.uiState.value.origins.keys).containsExactly("v0", "m0", "l0", "v1")
            assertThat(searchCalls).hasSize(1)

            // Opt in: the observed-mix coordinator order is now applied explicitly.
            trialFlow.value = true
            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()
            assertThat(
                session.uiState.value.videos
                    .map { it.id },
            ).containsExactly("l0", "m0", "v0", "v1").inOrder()
            assertThat(HomeFeedCache.videos.map { it.id }).containsExactly("l0", "m0", "v0", "v1").inOrder()
            // Persistent cache save remains the non-trial lane order for the next default load.
            assertThat(savedFeeds.last()).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(session.uiState.value.origins.keys).containsExactly("l0", "m0", "v0", "v1")
            assertThat(searchCalls).hasSize(2)

            // Toggle back off: exact default order and state return.
            trialFlow.value = false
            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()
            assertThat(
                session.uiState.value.videos
                    .map { it.id },
            ).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(HomeFeedCache.videos.map { it.id }).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(savedFeeds.last()).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(searchCalls).hasSize(3)

            // Network and ranking pipeline work was identical for each load; shadow wrote no impressions.
            coVerify(exactly = 3) { FlowNeuroEngine.generateDiscoveryQueries(any()) }
            coVerify(exactly = 3) { feedSources.fetchRelatedGraph(any(), any(), any()) }
            coVerify(exactly = 3) { repository.enrichLikelyCollabAvatarStacks(any(), any()) }
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `loader drops duplicate identities and catalog-only rows before ranking and shadow`() =
        runTest(dispatcher) {
            val raw =
                listOf(
                    video("v0"),
                    video("m0", isMusic = true),
                    video("v0"),
                    video("catalog", isCatalogOnly = true),
                    video("short", isShort = true),
                    video("zero", duration = 0),
                    video("v1"),
                )
            searchHandler = { _, _ -> Result.success(raw to null) }
            val loader = loader(this)
            val saved = slot<List<Video>>()
            coEvery { persistentHomeFeedCache.saveLastFeed(capture(saved), any()) } just Runs

            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()

            val state = session.uiState.value
            assertThat(state.videos.map { it.id }).containsExactly("v0", "m0", "v1").inOrder()
            assertThat(state.videos.map { it.id }).doesNotContain("catalog")
            assertThat(state.videos.map { it.id }).doesNotContain("short")
            assertThat(state.videos.map { it.id }).doesNotContain("zero")
            assertThat(state.origins.keys).containsExactly("v0", "m0", "v1")
            assertThat(saved.captured.map { it.id }).containsExactly("v0", "m0", "v1").inOrder()
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `a stale forced refresh cannot overwrite the newer load or persist the old feed`() =
        runTest(dispatcher) {
            val first = listOf(video("stale-0"), video("stale-1"))
            val second = listOf(video("fresh-0"), video("fresh-1"), video("fresh-2"))
            val gate = CompletableDeferred<Unit>()
            var call = 0
            searchHandler = { _, _ ->
                if (call++ == 0) {
                    gate.await()
                    Result.success(first to null)
                } else {
                    Result.success(second to null)
                }
            }
            val loader = loader(this)
            val saved = mutableListOf<List<String>>()
            coEvery { persistentHomeFeedCache.saveLastFeed(any(), any()) } answers {
                saved += firstArg<List<Video>>().map { it.id }
                Unit
            }

            loader.loadFlowFeed(forceRefresh = true)
            runCurrent()
            loader.loadFlowFeed(forceRefresh = true)
            runCurrent()
            gate.complete(Unit)
            advanceUntilIdle()

            assertThat(
                session.uiState.value.videos
                    .map { it.id },
            ).containsExactly("fresh-0", "fresh-1", "fresh-2")
                .inOrder()
            assertThat(session.uiState.value.origins.keys).containsExactly("fresh-0", "fresh-1", "fresh-2")
            assertThat(saved).hasSize(1)
            assertThat(saved.single()).containsExactly("fresh-0", "fresh-1", "fresh-2").inOrder()
            assertThat(searchCalls).hasSize(2)
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `shadow comparison and trial order stay pure and invoke no engine or network work`() =
        runTest(dispatcher) {
            val fixture = mixedFixture()
            val catalog = video("catalog", isCatalogOnly = true)
            val inventory =
                listOf(
                    ShadowCandidate(fixture[0], FeedSource.DISCOVERY, liveIndex = 0),
                    ShadowCandidate(fixture[0], FeedSource.SUBS, liveIndex = 9),
                    ShadowCandidate(fixture[1], FeedSource.DISCOVERY, liveIndex = 1),
                    ShadowCandidate(fixture[2], FeedSource.DISCOVERY, liveIndex = 2),
                    ShadowCandidate(fixture[3], FeedSource.DISCOVERY, liveIndex = 3),
                    ShadowCandidate(catalog, FeedSource.DISCOVERY, liveIndex = 4),
                )
            val liveBefore = fixture.map { it.id }
            val inventoryBefore = inventory.map { it.video.id to it.liveIndex }

            val reportOff = HomeShadowComparison.compare(fixture, inventory)
            val trialOn = HomeShadowComparison.trialOrder(fixture, inventory)
            val reportOn = HomeShadowComparison.compare(trialOn, inventory)
            val trialOffAgain = HomeShadowComparison.trialOrder(fixture, inventory)
            val trialOnAgain = HomeShadowComparison.trialOrder(trialOn, inventory)

            assertThat(fixture.map { it.id }).isEqualTo(liveBefore)
            assertThat(inventory.map { it.video.id to it.liveIndex }).isEqualTo(inventoryBefore)
            assertThat(reportOff.observedShares.duplicatesDropped).isEqualTo(1)
            assertThat(reportOff.observedShares.excludedLeaks).isEqualTo(0)
            assertThat(reportOff.equalShares.excludedLeaks).isEqualTo(0)
            assertThat(trialOn.map { it.id }).containsExactly("l0", "m0", "v0", "v1").inOrder()
            assertThat(trialOn.map { it.id }).doesNotContain("catalog")
            assertThat(trialOnAgain.map { it.id }).containsExactly("l0", "m0", "v0", "v1").inOrder()
            assertThat(trialOffAgain.map { it.id }).containsExactly("l0", "m0", "v0", "v1").inOrder()
            assertThat(reportOn.observedShares.excludedLeaks).isEqualTo(0)

            coVerify(exactly = 0) { FlowNeuroEngine.generateDiscoveryQueries(any()) }
            coVerify(exactly = 0) { FlowNeuroEngine.rank(any(), any(), any(), any()) }
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
            assertThat(searchCalls).isEmpty()
        }

    @Test
    fun `cached launch holds pending feed across generations and trial toggles`() =
        runTest(dispatcher) {
            val cachedV0 = video("v0").copy(title = "Cached v0")
            val cachedExtra = video("cached-extra")
            val cached = listOf(cachedV0, cachedExtra)
            val priorOrigins =
                mapOf(
                    "v0" to HomeCardOrigin.channelMemory,
                    "cached-extra" to HomeCardOrigin.related("old seed"),
                )
            session.uiState.value = HomeUiState(videos = cached, origins = priorOrigins, isFlowFeed = true)
            session.cachedOnScreenIds = cached.mapTo(HashSet()) { it.id }
            searchHandler = { _, _ -> Result.success(mixedFixture() to null) }
            val loader = loader(this)

            trialFlow.value = false
            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()

            val offState = session.uiState.value
            assertThat(offState.videos).isEqualTo(cached)
            assertThat(offState.origins).isEqualTo(priorOrigins)
            val generation1 = session.feedGeneration
            val pendingOff = checkNotNull(offState.pendingFeed)
            assertThat(pendingOff.videos.map { it.id }).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(pendingOff.origins.keys).containsExactly("v0", "m0", "l0", "v1")
            pendingOff.origins.values.forEach { assertThat(it).isEqualTo(HomeCardOrigin.search("fixture query")) }

            val cachedIds = checkNotNull(session.cachedOnScreenIds)
            val appendedOff = offState.withSettledPendingFeed(cachedIds, watchedIds = emptySet(), append = true)
            assertThat(appendedOff.videos.map { it.id })
                .containsExactly("v0", "cached-extra", "m0", "l0", "v1")
                .inOrder()
            assertThat(appendedOff.videos.first().title).isEqualTo("Cached v0")
            assertThat(appendedOff.origins["v0"]).isEqualTo(HomeCardOrigin.channelMemory)
            assertThat(appendedOff.origins["cached-extra"]).isEqualTo(HomeCardOrigin.related("old seed"))
            val appliedOff = offState.withSettledPendingFeed(cachedIds, watchedIds = emptySet(), append = false)
            assertThat(appliedOff.videos.map { it.id }).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(appliedOff.origins["v0"]).isEqualTo(HomeCardOrigin.search("fixture query"))

            trialFlow.value = true
            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()

            val onState = session.uiState.value
            assertThat(session.feedGeneration).isEqualTo(generation1 + 1)
            assertThat(onState.videos).isEqualTo(cached)
            assertThat(onState.origins).isEqualTo(priorOrigins)
            val pendingOn = checkNotNull(onState.pendingFeed)
            assertThat(pendingOn).isNotSameInstanceAs(pendingOff)
            assertThat(pendingOn.videos.map { it.id }).containsExactly("l0", "m0", "v0", "v1").inOrder()
            assertThat(pendingOff.videos.map { it.id }).containsExactly("v0", "m0", "l0", "v1").inOrder()

            val appendedOn = onState.withSettledPendingFeed(cachedIds, watchedIds = emptySet(), append = true)
            assertThat(appendedOn.videos.map { it.id })
                .containsExactly("v0", "cached-extra", "l0", "m0", "v1")
                .inOrder()
            assertThat(appendedOn.origins["v0"]).isEqualTo(HomeCardOrigin.channelMemory)
            val appliedOn = onState.withSettledPendingFeed(cachedIds, watchedIds = emptySet(), append = false)
            assertThat(appliedOn.videos.map { it.id }).containsExactly("l0", "m0", "v0", "v1").inOrder()
            assertThat(appliedOn.origins["v0"]).isEqualTo(HomeCardOrigin.search("fixture query"))
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }

    @Test
    fun `fresh account session loads direct feed without pending carryover or old origins`() =
        runTest(dispatcher) {
            HomeFeedCache.clear()
            searchHandler = { _, _ -> Result.success(mixedFixture() to null) }
            session =
                HomeFeedSession(
                    subscriptionRepository = subscriptionRepository,
                    playerPreferences = playerPreferences,
                    searchPages =
                        HomeSearchPages({ queryText, continuation ->
                            searchCalls += queryText to continuation
                            searchHandler(queryText, continuation)
                        }),
                )
            val loader = loader(this)

            loader.loadFlowFeed(forceRefresh = true)
            advanceUntilIdle()

            val state = session.uiState.value
            assertThat(state.pendingFeed).isNull()
            assertThat(state.videos.map { it.id }).containsExactly("v0", "m0", "l0", "v1").inOrder()
            assertThat(state.origins.keys).containsExactly("v0", "m0", "l0", "v1")
            state.origins.values.forEach { assertThat(it).isEqualTo(HomeCardOrigin.search("fixture query")) }
            coVerify(exactly = 0) { FlowNeuroEngine.recordFeedImpressions(any()) }
        }
}
