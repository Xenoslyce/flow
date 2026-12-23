package io.github.aedev.flow.ui.components.music.section

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.aedev.flow.ui.screens.music.MusicUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MusicHomeFeedOptionalSurpriseTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Composable
    private fun FeedWithoutSurprise() {
        val gridState = rememberLazyGridState()
        MaterialTheme {
            LazyColumn {
                musicHomeFeed(
                    uiState = MusicUiState(),
                    sectionOrder = HomeSectionType.values().toList(),
                    quickPickTracks = emptyList(),
                    speedDialTracks = emptyList(),
                    popularArtists = emptyList(),
                    library = MusicHomeLibrary(),
                    quickPicksGridState = gridState,
                    onSongClick = { _, _, _ -> },
                    onVideoClick = {},
                    onArtistClick = {},
                    onAlbumClick = {},
                    onMoodsClick = {},
                    onChipToggle = {},
                    onTrackMenu = {},
                    onCollectionMenu = {},
                    onLoadMore = {},
                    onChipRetry = {},
                    onChipLoadMore = {},
                )
            }
        }
    }

    @Composable
    private fun FeedWithSurprise(onClick: () -> Unit) {
        val gridState = rememberLazyGridState()
        MaterialTheme {
            LazyColumn {
                musicHomeFeed(
                    uiState = MusicUiState(),
                    sectionOrder = HomeSectionType.values().toList(),
                    quickPickTracks = emptyList(),
                    speedDialTracks = emptyList(),
                    popularArtists = emptyList(),
                    library = MusicHomeLibrary(),
                    quickPicksGridState = gridState,
                    onSongClick = { _, _, _ -> },
                    onVideoClick = {},
                    onArtistClick = {},
                    onAlbumClick = {},
                    onMoodsClick = {},
                    onChipToggle = {},
                    onTrackMenu = {},
                    onSurpriseMe = onClick,
                    onCollectionMenu = {},
                    onLoadMore = {},
                    onChipRetry = {},
                    onChipLoadMore = {},
                )
            }
        }
    }

    @Test
    fun omittedSurpriseCallbackCompilesAndDoesNotRenderADeadButton() {
        composeRule.setContent { FeedWithoutSurprise() }

        composeRule.onNodeWithText("Surprise me").assertDoesNotExist()
        composeRule.onNodeWithText("An unexpected song from your taste and listening history").assertDoesNotExist()
    }

    @Test
    fun suppliedSurpriseCallbackShowsAndClicksTheButton() {
        var clicks = 0
        composeRule.setContent { FeedWithSurprise { clicks++ } }

        composeRule.onNodeWithText("Surprise me").performClick()
        composeRule.waitForIdle()

        assertEquals(1, clicks)
    }
}
