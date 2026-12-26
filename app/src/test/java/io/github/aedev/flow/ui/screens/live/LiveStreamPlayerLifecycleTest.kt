/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveSources
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.DVIDS_ID
import io.github.aedev.flow.data.video.browse.DVIDS_PAGE_HTML
import io.github.aedev.flow.data.video.browse.DVIDS_PAGE_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_XML
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.UBU_FILM_HTML
import io.github.aedev.flow.data.video.browse.UBU_PAGE_URL
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveStreamPlayerLifecycleTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private class FakePlayer {
        val player: ExoPlayer = mockk(relaxed = true)
        private val listeners = mutableListOf<Player.Listener>()
        var releases = 0
            private set
        var onRelease: () -> Unit = {}

        init {
            every { player.addListener(any()) } answers { listeners += firstArg<Player.Listener>() }
            every { player.release() } answers {
                releases++
                onRelease()
            }
        }

        fun fail(code: Int) {
            listeners.forEach { it.onPlayerError(PlaybackException("test", null, code)) }
        }
    }

    private fun recipeViewModel(
        resolver: VideoRecipeResolver,
        nativeDiscovery: NativeProviderCatalogDiscovery? = null,
        savedStateHandle: SavedStateHandle =
            SavedStateHandle(
                mapOf(
                    LiveStreamViewModel.ARG_RECIPE_ID to AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                    LiveStreamViewModel.ARG_RECIPE_CATEGORY to VideoBrowseCategory.MOVIES.name,
                    LiveStreamViewModel.ARG_RECIPE_TARGET to "david",
                ),
            ),
    ): LiveStreamViewModel =
        LiveStreamViewModel(
            savedStateHandle = savedStateHandle,
            context = mockk(relaxed = true),
            sources = mockk(relaxed = true),
            chatReader = mockk<LiveChatReader>(relaxed = true),
            recipeResolver = resolver,
            nativeDiscovery = nativeDiscovery,
        )

    @Test
    fun `releasing the player during clear ignores a synchronous release error`() =
        runTest(dispatcher) {
            val fake = FakePlayer()
            val viewModel =
                recipeViewModel(
                    resolver = { _, _ -> VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/master.m3u8") },
                )
            viewModel.playerFactory = { recipeId ->
                assertThat(recipeId).isEqualTo(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA)
                fake.player
            }
            advanceUntilIdle()
            val ready = viewModel.load.value
            assertThat(ready).isInstanceOf(LiveLoad.ReadyRecipe::class.java)
            assertThat(viewModel.player).isSameInstanceAs(fake.player)
            fake.onRelease = { fake.fail(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED) }

            val store = ViewModelStore()
            store.put("live", viewModel)
            store.clear()

            assertThat(fake.releases).isEqualTo(1)
            assertThat(viewModel.player).isNull()
            assertThat(viewModel.load.value).isEqualTo(ready)
        }

    @Test
    fun `retry after an exhausted plan rebuilds the player for the new recipe and ignores the old player`() =
        runTest(dispatcher) {
            var ubuAvailable = false
            val fetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        UBU_CATALOG_URL -> if (ubuAvailable) UBU_CATALOG_HTML else null
                        UBU_PAGE_URL -> UBU_FILM_HTML
                        DVIDS_RSS_URL -> DVIDS_RSS_XML
                        DVIDS_PAGE_URL -> DVIDS_PAGE_HTML
                        else -> null
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, Dispatchers.Unconfined) { NATIVE_FIXED_NOW }
            val ubu =
                VideoRecipePlaybackRequest(
                    recipeId = NativeVideoProvider.UBU.recipeId,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto"),
                    expectedContentId = "aalto",
                )
            val dvids =
                VideoRecipePlaybackRequest(
                    recipeId = NativeVideoProvider.DVIDS.recipeId,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, DVIDS_ID),
                    expectedContentId = DVIDS_ID,
                )
            val players = mutableListOf<Pair<String?, FakePlayer>>()
            val viewModel =
                recipeViewModel(
                    resolver = { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                    nativeDiscovery = discovery,
                    savedStateHandle =
                        SavedStateHandle(
                            mapOf(
                                LiveStreamViewModel.ARG_RECIPE_ID to ubu.recipeId,
                                LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                                LiveStreamViewModel.ARG_RECIPE_CATEGORY to VideoBrowseCategory.MOVIES.name,
                                LiveStreamViewModel.ARG_RECIPE_TARGET to "aalto",
                                LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to "aalto",
                                LiveStreamViewModel.ARG_RECIPE_FALLBACKS to
                                    checkNotNull(encodeLiveRecipeFallbacks(ubu, listOf(dvids))),
                            ),
                        ),
                )
            viewModel.playerFactory = { recipeId ->
                FakePlayer().also { players += recipeId to it }.player
            }
            advanceUntilIdle()

            assertThat(viewModel.load.value).isInstanceOf(LiveLoad.ReadyRecipe::class.java)
            assertThat(players.map { it.first }).containsExactly(NativeVideoProvider.DVIDS.recipeId)
            val first = players.single().second
            first.fail(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
            assertThat(viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
            assertThat(first.releases).isEqualTo(0)

            ubuAvailable = true
            viewModel.retry()
            advanceUntilIdle()

            assertThat(players.map { it.first })
                .containsExactly(NativeVideoProvider.DVIDS.recipeId, NativeVideoProvider.UBU.recipeId)
                .inOrder()
            assertThat(first.releases).isEqualTo(1)
            val second = players.last().second
            assertThat(second.releases).isEqualTo(0)
            assertThat(viewModel.player).isSameInstanceAs(second.player)
            val ready = viewModel.load.value
            assertThat(ready).isInstanceOf(LiveLoad.ReadyRecipe::class.java)

            first.fail(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)

            assertThat(viewModel.player).isSameInstanceAs(second.player)
            assertThat(second.releases).isEqualTo(0)
            assertThat(viewModel.load.value).isEqualTo(ready)
            assertThat(players).hasSize(2)
        }
}
