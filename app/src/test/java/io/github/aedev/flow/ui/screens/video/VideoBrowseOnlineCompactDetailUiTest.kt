/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.OnlineMediaKind
import io.github.aedev.flow.data.video.browse.OnlineTitle
import io.github.aedev.flow.data.video.browse.OnlineTitleSearchResult
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w500dp-h891dp")
class VideoBrowseOnlineCompactDetailUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `compact selected title labels the kind and offers back to results`() {
        val title = OnlineTitle("tt0133093", OnlineMediaKind.MOVIE, "Inception", year = 1999)
        var backs = 0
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
                    discovery = OnlineProviderLookupUiState.Idle,
                    onTitleClick = {},
                    onEpisodeClick = {},
                    onRetrySearch = {},
                    onRetryDiscovery = {},
                    onBackToResults = { backs++ },
                )
            }
        }

        rule.onNodeWithText(context.getString(R.string.video_browse_online_kind_movie)).assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_online_back_to_results))
            .assertExists()
            .performClick()
        rule.waitForIdle()
        assertThat(backs).isEqualTo(1)
    }
}
