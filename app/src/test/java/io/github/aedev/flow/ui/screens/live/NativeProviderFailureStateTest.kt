/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveSources
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeCatalogResult
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OKRU_ID
import io.github.aedev.flow.data.video.browse.OKRU_PAGE_URL
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.RecipePageInvalidException
import io.github.aedev.flow.data.video.browse.RecipePageLoginRequiredException
import io.github.aedev.flow.data.video.browse.RecipePageNotFoundException
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.okRuPageHtml
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NativeProviderFailureStateTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `okru login redirect surfaces login required with cached title and no player`() =
        runTest(dispatcher) {
            val fetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        OKRU_CATALOG_URL -> OKRU_CATALOG_HTML
                        OKRU_PAGE_URL -> throw RecipePageLoginRequiredException()
                        else -> null
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            assertThat(discovery.discover(NativeVideoProvider.OK_RU)).isInstanceOf(NativeCatalogResult.Loaded::class.java)
            val viewModel = nativeViewModel(discovery)
            advanceUntilIdle()

            assertThat(viewModel.recipe)
                .isEqualTo(
                    LiveRecipeInfo(
                        title = "Morning Broadcast",
                        channelName = "OK.ru",
                        format = VideoEntryFormat.ORIGINAL_VOD,
                        availability = VideoEntryAvailability.PLAYABLE,
                    ),
                )
            assertThat(viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.LOGIN_REQUIRED, isRecipe = true))
            assertThat(viewModel.player).isNull()
        }

    @Test
    fun `okru stalled resolution times out with network failure and keeps cached title`() =
        try {
            stalledBody()
        } catch (e: Throwable) {
            throw AssertionError(
                "DIAG leaked: " + e.suppressedExceptions.joinToString("\n=====\n") { it.stackTraceToString().take(4000) },
                e,
            )
        }

    private fun stalledBody() =
        runTest(dispatcher) {
            val fetcher =
                object : RecipePageFetcher {
                    override fun fetch(url: String): String = throw RecipePageInvalidException()

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String = throw RecipePageInvalidException()

                    override suspend fun fetchSuspending(
                        recipeId: String,
                        url: String,
                    ): String =
                        when (url) {
                            OKRU_CATALOG_URL -> OKRU_CATALOG_HTML
                            OKRU_PAGE_URL -> awaitCancellation()
                            else -> throw RecipePageNotFoundException()
                        }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            assertThat(discovery.discover(NativeVideoProvider.OK_RU)).isInstanceOf(NativeCatalogResult.Loaded::class.java)
            val viewModel = nativeViewModel(discovery)
            runCurrent()
            assertThat(viewModel.load.value).isEqualTo(LiveLoad.Loading)

            advanceUntilIdle()
            assertThat(viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
            assertThat(viewModel.recipe?.title).isEqualTo("Morning Broadcast")
            assertThat(viewModel.recipe?.channelName).isEqualTo("OK.ru")
            assertThat(viewModel.player).isNull()
        }

    @Test
    fun `retry after stalled start ignores late first result and reports the new failure`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            var pageCalls = 0
            val fetcher =
                object : RecipePageFetcher {
                    override fun fetch(url: String): String = throw RecipePageInvalidException()

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String = throw RecipePageInvalidException()

                    override suspend fun fetchSuspending(
                        recipeId: String,
                        url: String,
                    ): String =
                        when (url) {
                            OKRU_CATALOG_URL -> {
                                OKRU_CATALOG_HTML
                            }

                            OKRU_PAGE_URL -> {
                                pageCalls++
                                if (pageCalls == 1) {
                                    try {
                                        gate.await()
                                    } catch (ignored: CancellationException) {
                                        // A late success from the cancelled request must not publish.
                                    }
                                    okRuPageHtml()
                                } else {
                                    throw RecipePageNotFoundException()
                                }
                            }

                            else -> {
                                throw RecipePageNotFoundException()
                            }
                        }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            assertThat(discovery.discover(NativeVideoProvider.OK_RU)).isInstanceOf(NativeCatalogResult.Loaded::class.java)
            val viewModel = nativeViewModel(discovery)
            runCurrent()
            assertThat(viewModel.load.value).isEqualTo(LiveLoad.Loading)
            assertThat(pageCalls).isEqualTo(1)

            viewModel.retry()
            advanceUntilIdle()
            gate.complete(Unit)
            advanceUntilIdle()

            assertThat(pageCalls).isEqualTo(2)
            assertThat(viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            assertThat(viewModel.recipe?.title).isEqualTo("Morning Broadcast")
            assertThat(viewModel.player).isNull()
        }

    private fun nativeViewModel(discovery: NativeProviderCatalogDiscovery): LiveStreamViewModel =
        LiveStreamViewModel(
            savedStateHandle =
                SavedStateHandle(
                    mapOf(
                        LiveStreamViewModel.ARG_RECIPE_ID to NativeVideoProvider.OK_RU.recipeId,
                        LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                        LiveStreamViewModel.ARG_RECIPE_CATEGORY to VideoBrowseCategory.MOVIES.name,
                        LiveStreamViewModel.ARG_RECIPE_TARGET to OKRU_ID,
                        LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to OKRU_ID,
                    ),
                ),
            context = ApplicationProvider.getApplicationContext(),
            sources = mockk<LiveSources>(relaxed = true),
            chatReader = mockk<LiveChatReader>(relaxed = true),
            recipeResolver = VideoRecipeResolver { _, _ -> error("native playback must not use the static resolver") },
            nativeDiscovery = discovery,
        )
}
