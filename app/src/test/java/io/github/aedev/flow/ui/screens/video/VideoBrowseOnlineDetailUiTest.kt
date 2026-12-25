/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlinePlaybackCandidate
import io.github.aedev.flow.data.video.browse.OnlinePlaybackState
import io.github.aedev.flow.data.video.browse.OnlineProviderDiscoveryResult
import io.github.aedev.flow.data.video.browse.OnlineProviderMatch
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.OnlineTitleSearchResult
import io.github.aedev.flow.data.video.browse.ProviderCatalogRecord
import io.github.aedev.flow.data.video.browse.ProviderMatchStatus
import io.github.aedev.flow.data.video.browse.ProviderMediaKind
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1000dp-h891dp")
class VideoBrowseOnlineDetailUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `provider diagnostics collapse behind an accessible disclosure`() {
        val title =
            OnlineTitle(
                imdbId = "tt0133093",
                kind = OnlineMediaKind.MOVIE,
                title = "Inception",
                year = 1999,
            )
        val provider =
            OnlineProviderMatch(
                providerId = "a",
                providerName = "Provider A",
                host = "a.test",
                url = "https://a.test/movie/tt0133093",
                status = ProviderMatchStatus.CONFIRMED,
                evidence = "Inception | A",
                playback = OnlinePlaybackState.NOT_RESOLVED,
            )
        rule.setContent {
            MaterialTheme {
                VideoBrowseOnlineSearchBody(
                    state =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = "Inception",
                                kinds = setOf(OnlineMediaKind.MOVIE),
                                titles = listOf(title),
                            ),
                        ),
                    selectedTitleKey = title.catalogKey,
                    selectedEpisode = null,
                    discovery =
                        OnlineProviderLookupUiState.Loaded(
                            OnlineProviderDiscoveryResult(title = title, providers = listOf(provider)),
                        ),
                    onTitleClick = {},
                    onEpisodeClick = {},
                    onRetrySearch = {},
                    onRetryDiscovery = {},
                )
            }
        }

        rule.onNodeWithText("Provider A").assertExists()
        rule.onNodeWithText("Evidence: Inception | A").assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_playback_unresolved))
            .assertExists()

        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_provider_details_hide))
            .performClick()

        rule.onNodeWithText("Provider A").assertDoesNotExist()
        rule.onNodeWithText("Evidence: Inception | A").assertDoesNotExist()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_playback_unresolved))
            .assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_provider_details_show))
            .assertExists()

        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_provider_details_show))
            .performClick()

        rule.onNodeWithText("Provider A").assertExists()
    }

    @Test
    fun `verified playback keeps one primary play and exposes other sources separately`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception", year = 1999)
        val firstProvider = NativeVideoProvider.UBU
        val secondProvider = NativeVideoProvider.DVIDS
        val firstRecord =
            ProviderCatalogRecord(
                recipeId = firstProvider.recipeId,
                stableId = "inception",
                providerContentId = "inception",
                kind = ProviderMediaKind.FILM,
                title = "Inception",
                channelName = firstProvider.displayName,
                durationSeconds = 3600,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.OFFICIAL_FILM,
            )
        val secondRecord =
            ProviderCatalogRecord(
                recipeId = secondProvider.recipeId,
                stableId = "inception-dvids",
                providerContentId = "inception-dvids",
                kind = ProviderMediaKind.FILM,
                title = "Inception",
                channelName = secondProvider.displayName,
                durationSeconds = 3600,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.OFFICIAL_FILM,
            )
        val firstRequest =
            VideoRecipePlaybackRequest(
                recipeId = firstProvider.recipeId,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "inception"),
                expectedContentId = "inception",
            )
        val secondRequest =
            VideoRecipePlaybackRequest(
                recipeId = secondProvider.recipeId,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "inception-dvids"),
                expectedContentId = "inception-dvids",
            )
        val playback =
            OnlinePlaybackAssessment(
                candidates =
                    listOf(
                        OnlinePlaybackCandidate(
                            provider = firstProvider,
                            record = firstRecord,
                            request = firstRequest,
                            category = VideoBrowseCategory.MOVIES,
                        ),
                        OnlinePlaybackCandidate(
                            provider = secondProvider,
                            record = secondRecord,
                            request = secondRequest,
                            category = VideoBrowseCategory.MOVIES,
                        ),
                    ),
            )
        val played = ArrayList<VideoRecipePlaybackRequest>()
        rule.setContent {
            MaterialTheme {
                VideoBrowseOnlineSearchBody(
                    state =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = "Inception",
                                kinds = setOf(OnlineMediaKind.MOVIE),
                                titles = listOf(title),
                            ),
                        ),
                    selectedTitleKey = title.catalogKey,
                    selectedEpisode = null,
                    discovery =
                        OnlineProviderLookupUiState.Loaded(
                            result = OnlineProviderDiscoveryResult(title = title),
                            playback = playback,
                        ),
                    onTitleClick = {},
                    onEpisodeClick = {},
                    onRetrySearch = {},
                    onRetryDiscovery = {},
                    onRecipePlay = { played += it },
                )
            }
        }

        rule.onAllNodesWithText(context.getString(R.string.play)).assertCountEquals(1)
        rule.onNodeWithText(context.getString(R.string.play)).performClick()
        rule.waitForIdle()
        assertThat(played).containsExactly(firstRequest)

        rule
            .onNodeWithText(
                context.getString(
                    R.string.video_browse_online_play_from,
                    secondProvider.displayName,
                ),
            ).performClick()
        rule.waitForIdle()
        assertThat(played).containsExactly(firstRequest, secondRequest).inOrder()
    }
}
