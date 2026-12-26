/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.EpisodeMatchStatus
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OnlineEpisode
import io.github.aedev.flow.data.video.browse.OnlineEpisodeMatch
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlinePlaybackCandidate
import io.github.aedev.flow.data.video.browse.OnlinePlaybackGapReason
import io.github.aedev.flow.data.video.browse.OnlinePlaybackGapSource
import io.github.aedev.flow.data.video.browse.OnlinePlaybackLimitation
import io.github.aedev.flow.data.video.browse.OnlinePlaybackState
import io.github.aedev.flow.data.video.browse.OnlineProviderCapabilityGap
import io.github.aedev.flow.data.video.browse.OnlineProviderDiscoveryResult
import io.github.aedev.flow.data.video.browse.OnlineProviderMatch
import io.github.aedev.flow.data.video.browse.OnlineSearchFailure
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
import io.github.aedev.flow.ui.screens.live.liveRecipeRoute
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1000dp-h891dp")
class VideoBrowseOnlineSearchUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `complete empty online search shows its own empty state`() {
        rule.setContent {
            MaterialTheme {
                VideoBrowseOnlineSearchBody(
                    state =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = "Nothing",
                                kinds = setOf(OnlineMediaKind.MOVIE, OnlineMediaKind.SERIES),
                            ),
                        ),
                    selectedTitleKey = null,
                    selectedEpisode = null,
                    discovery = OnlineProviderLookupUiState.Idle,
                    onTitleClick = {},
                    onEpisodeClick = {},
                    onRetrySearch = {},
                    onRetryDiscovery = {},
                )
            }
        }

        rule.onNodeWithText(context.getString(R.string.video_browse_online_search_empty_title)).assertExists()
        rule.onNodeWithText("No movie or series catalog title matched \"Nothing\".").assertExists()
        rule.onNodeWithText(context.getString(R.string.video_browse_online_search_error)).assertDoesNotExist()
    }

    @Test
    fun `failed online search shows an error with retry`() {
        var retries = 0
        rule.setContent {
            MaterialTheme {
                VideoBrowseOnlineSearchBody(
                    state =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = "Gone",
                                kinds = setOf(OnlineMediaKind.MOVIE, OnlineMediaKind.SERIES),
                                failures = listOf(OnlineSearchFailure("search:movie", message = "HTTP 503")),
                            ),
                        ),
                    selectedTitleKey = null,
                    selectedEpisode = null,
                    discovery = OnlineProviderLookupUiState.Idle,
                    onTitleClick = {},
                    onEpisodeClick = {},
                    onRetrySearch = { retries++ },
                    onRetryDiscovery = {},
                )
            }
        }

        rule.onNodeWithText(context.getString(R.string.video_browse_online_search_error)).assertExists()
        rule.onNodeWithText(context.getString(R.string.action_retry)).performClick()
        assertThat(retries).isEqualTo(1)
        rule.onNodeWithText(context.getString(R.string.video_browse_online_search_empty_title)).assertDoesNotExist()
    }

    @Test
    fun `provider page evidence is separate from episode evidence and has no play action`() {
        val title =
            OnlineTitle(
                imdbId = "tt11280740",
                kind = OnlineMediaKind.SERIES,
                title = "Severance",
                year = 2022,
                episodes = listOf(OnlineEpisode(season = 1, episode = 1, title = "Good News About Hell")),
            )
        val provider =
            OnlineProviderMatch(
                providerId = "a",
                providerName = "Provider A",
                host = "a.test",
                url = "https://a.test/tv/95396",
                status = ProviderMatchStatus.CONFIRMED,
                evidence = "Severance | A",
                episode =
                    OnlineEpisodeMatch(
                        request = OnlineEpisodeRequest(1, 1),
                        url = "https://a.test/tv/95396/1/1",
                        status = EpisodeMatchStatus.CONFIRMED,
                        evidence = "Severance Season 1 Episode 1 | A",
                    ),
                playback = OnlinePlaybackState.NOT_RESOLVED,
            )
        var selectedTitleKey by mutableStateOf<String?>(null)
        var discovery by mutableStateOf<OnlineProviderLookupUiState>(OnlineProviderLookupUiState.Idle)
        val clicked = ArrayList<OnlineTitle>()
        rule.setContent {
            MaterialTheme {
                VideoBrowseOnlineSearchBody(
                    state =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = "Severance",
                                kinds = setOf(OnlineMediaKind.SERIES),
                                titles = listOf(title),
                                failures = listOf(OnlineSearchFailure("search:movie", message = "HTTP 503")),
                            ),
                        ),
                    selectedTitleKey = selectedTitleKey,
                    selectedEpisode = OnlineEpisodeRequest(1, 1),
                    discovery = discovery,
                    onTitleClick = { clickedTitle ->
                        clicked += clickedTitle
                        selectedTitleKey = clickedTitle.catalogKey
                        discovery =
                            OnlineProviderLookupUiState.Loaded(
                                OnlineProviderDiscoveryResult(title = clickedTitle, providers = listOf(provider)),
                                episode = OnlineEpisodeRequest(1, 1),
                            )
                    },
                    onEpisodeClick = {},
                    onRetrySearch = {},
                    onRetryDiscovery = {},
                )
            }
        }

        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_search_partial_failure))
            .assertExists()
        rule.onNodeWithText("Severance").performClick()
        assertThat(clicked).containsExactly(title)

        rule.onNodeWithText("Provider A").assertExists().assertHasNoClickAction()
        rule.onNodeWithText("Evidence: Severance | A").assertExists()
        rule.onNodeWithText(context.getString(R.string.video_browse_online_episode_page_header)).assertExists()
        rule.onNodeWithText("Evidence: Severance Season 1 Episode 1 | A").assertExists()
        rule.onNodeWithText(context.getString(R.string.video_browse_online_playback_unresolved)).assertExists()
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.video_browse_online_search_partial_failure)).assertExists()
    }

    @Test
    fun `episode metadata selection requests that episode`() {
        val title =
            OnlineTitle(
                imdbId = "tt11280740",
                kind = OnlineMediaKind.SERIES,
                title = "Severance",
                episodes =
                    listOf(
                        OnlineEpisode(season = 1, episode = 1, title = "Good News About Hell"),
                        OnlineEpisode(season = 1, episode = 2, title = "Half Loop"),
                        OnlineEpisode(season = 2, episode = 1, title = "Hello, Ms. Cobel"),
                    ),
            )
        val requested = ArrayList<OnlineEpisodeRequest>()
        rule.setContent {
            MaterialTheme {
                VideoBrowseOnlineSearchBody(
                    state =
                        OnlineTitleSearchUiState.Loaded(
                            OnlineTitleSearchResult(
                                query = "Severance",
                                kinds = setOf(OnlineMediaKind.SERIES),
                                titles = listOf(title),
                            ),
                        ),
                    selectedTitleKey = title.catalogKey,
                    selectedEpisode = null,
                    discovery =
                        OnlineProviderLookupUiState.Loaded(
                            OnlineProviderDiscoveryResult(title = title),
                        ),
                    onTitleClick = {},
                    onEpisodeClick = { requested += it },
                    onRetrySearch = {},
                    onRetryDiscovery = {},
                )
            }
        }

        rule.onNodeWithText(context.getString(R.string.video_browse_online_episodes_header)).assertExists()
        rule.onNodeWithText("Season 2").performClick()
        rule.onNodeWithText("S2 E1 · Hello, Ms. Cobel").performClick()
        assertThat(requested).containsExactly(OnlineEpisodeRequest(season = 2, episode = 1))
    }

    @Test
    fun `verified native playback candidate shows play and reports missing capabilities`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception", year = 1999)
        val record =
            ProviderCatalogRecord(
                recipeId = NativeVideoProvider.UBU.recipeId,
                stableId = "inception",
                providerContentId = "inception",
                kind = ProviderMediaKind.FILM,
                title = "Inception",
                channelName = "UbuWeb Film & Video",
                durationSeconds = 3600,
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.OFFICIAL_FILM,
            )
        val request =
            VideoRecipePlaybackRequest(
                recipeId = NativeVideoProvider.UBU.recipeId,
                input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "inception"),
                expectedContentId = "inception",
            )
        val playback =
            OnlinePlaybackAssessment(
                candidates =
                    listOf(
                        OnlinePlaybackCandidate(
                            provider = NativeVideoProvider.UBU,
                            record = record,
                            request = request,
                            category = VideoBrowseCategory.MOVIES,
                        ),
                    ),
                capabilityGaps =
                    listOf(
                        OnlineProviderCapabilityGap(
                            providerName = "7Movies",
                            reason = OnlinePlaybackGapReason.NO_NATIVE_PLAYBACK_ADAPTER,
                            source = OnlinePlaybackGapSource.ONLINE_PROVIDER_PAGE,
                            providerId = "7movies",
                        ),
                        OnlineProviderCapabilityGap(
                            providerName = "OK.ru",
                            reason = OnlinePlaybackGapReason.EPISODE_IDENTITY_MISSING,
                            source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                            providerId = NativeVideoProvider.OK_RU.recipeId,
                        ),
                    ),
                limitations = setOf(OnlinePlaybackLimitation.RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG),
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

        rule.onNodeWithText(context.getString(R.string.video_browse_online_playback_header)).assertExists()
        rule.onNodeWithText("UbuWeb Film & Video").assertExists()
        rule.onNodeWithText(context.getString(R.string.video_browse_online_capabilities_header)).assertExists()
        rule.onNodeWithText("7Movies").assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_capability_no_native_adapter))
            .assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_capability_episode_identity_missing))
            .assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_limit_year_unverified))
            .assertExists()
        rule.onNodeWithText(context.getString(R.string.play)).performClick()
        assertThat(played).containsExactly(request)
        assertThat(liveRecipeRoute(played.single()))
            .isEqualTo(
                "live/recipe/${NativeVideoProvider.UBU.recipeId}/title/MOVIES/inception" +
                    "?recipeExpectedContentId=inception",
            )
    }
}
