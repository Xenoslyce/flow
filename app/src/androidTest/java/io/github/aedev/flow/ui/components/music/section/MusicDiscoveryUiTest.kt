/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.components.music.section

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.ForgottenObsessionTrack
import io.github.aedev.flow.data.recommendation.music.MusicAffinity
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainDiscovery
import io.github.aedev.flow.data.recommendation.music.MusicTrackHistory
import io.github.aedev.flow.data.recommendation.music.MusicTrackMeta
import io.github.aedev.flow.ui.screens.music.MusicUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.random.Random

class MusicDiscoveryUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun meta(
        title: String,
        artist: String,
        artistKey: String = "UCFavourite",
    ) = MusicTrackMeta(title, artist, artistKey, "")

    private fun history(
        plays: Int,
        lastPlayedMs: Long,
        burstPlays: Int = 1,
        burstStartMs: Long = lastPlayedMs,
    ) = MusicTrackHistory(
        plays = plays,
        firstPlayedMs = lastPlayedMs - 300 * day,
        lastPlayedMs = lastPlayedMs,
        burstPlays = burstPlays,
        burstStartMs = burstStartMs,
    )

    private fun brainWith(vararg entries: Triple<String, MusicTrackMeta, MusicTrackHistory>): MusicBrain =
        MusicBrain().apply {
            artistAffinity["UCFavourite"] = MusicAffinity(plays = 30, score = 0.95, lastPlayed = now - 30 * day, display = "Favourite")
            entries.forEach { (id, entryMeta, entryHistory) ->
                trackMeta[id] = entryMeta
                trackHistory[id] = entryHistory
            }
        }

    @Test
    fun forgottenObsessionsKeepsDormantHistoryAndRejectsRecentHiddenOrSparseTracks() {
        val brain =
            brainWith(
                Triple(
                    "dormantBurst",
                    meta("Old Burst", "Favourite"),
                    history(plays = 5, lastPlayedMs = now - 90 * day, burstPlays = 5, burstStartMs = now - 91 * day),
                ),
                Triple(
                    "dormantFlat",
                    meta("Old Flat", "Favourite"),
                    history(plays = 4, lastPlayedMs = now - 100 * day, burstPlays = 1, burstStartMs = now - 110 * day),
                ),
                Triple(
                    "recentBurst",
                    meta("Recent Burst", "Favourite"),
                    history(plays = 5, lastPlayedMs = now - 5 * day, burstPlays = 5, burstStartMs = now - 6 * day),
                ),
                Triple(
                    "tooFewPlays",
                    meta("Sparse", "Favourite"),
                    history(plays = 3, lastPlayedMs = now - 90 * day, burstPlays = 3, burstStartMs = now - 91 * day),
                ),
                Triple(
                    "recentRing",
                    meta("Recent Ring", "Favourite"),
                    history(plays = 8, lastPlayedMs = now - 90 * day, burstPlays = 4, burstStartMs = now - 91 * day),
                ),
                Triple(
                    "blocked",
                    meta("Blocked", "Blocked", "UCBlocked"),
                    history(plays = 10, lastPlayedMs = now - 90 * day, burstPlays = 6, burstStartMs = now - 91 * day),
                ),
                Triple(
                    "disliked",
                    meta("Disliked", "Disliked", "UCDisliked"),
                    history(plays = 10, lastPlayedMs = now - 90 * day, burstPlays = 6, burstStartMs = now - 91 * day),
                ),
                Triple(
                    "blankMeta",
                    meta("", "Favourite"),
                    history(plays = 10, lastPlayedMs = now - 90 * day, burstPlays = 5, burstStartMs = now - 91 * day),
                ),
            )
        brain.trackPlays["recentRing"] = mutableListOf(now - day)
        brain.blockedArtists.add("UCBlocked")
        brain.dislikedArtists["UCDisliked"] = now - day
        brain.trackHistory["unmatched"] =
            history(plays = 50, lastPlayedMs = now - 90 * day, burstPlays = 10, burstStartMs = now - 91 * day)

        val picks = MusicBrainDiscovery.forgottenObsessions(brain, now, 10)

        assertEquals(listOf("dormantBurst", "dormantFlat"), picks.map { it.trackId })
        assertEquals(5, picks.first().history.plays)
        assertEquals(5, picks.first().history.burstPlays)
        assertEquals(now - 90 * day, picks.first().history.lastPlayedMs)
    }

    @Test
    fun surprisePickAvoidsRecentBlockedAndAlreadyPickedTracks() {
        val brain =
            brainWith(
                Triple(
                    "a",
                    meta("A", "Favourite"),
                    history(plays = 10, lastPlayedMs = now - 100 * day, burstPlays = 4, burstStartMs = now - 101 * day),
                ),
                Triple(
                    "b",
                    meta("B", "Favourite"),
                    history(plays = 6, lastPlayedMs = now - 50 * day, burstPlays = 2, burstStartMs = now - 51 * day),
                ),
                Triple(
                    "c",
                    meta("C", "Favourite"),
                    history(plays = 3, lastPlayedMs = now - 200 * day, burstPlays = 1, burstStartMs = now - 201 * day),
                ),
                Triple(
                    "recent",
                    meta("Recent", "Favourite"),
                    history(plays = 20, lastPlayedMs = now - day, burstPlays = 5, burstStartMs = now - 2 * day),
                ),
                Triple(
                    "blocked",
                    meta("Blocked", "Blocked", "UCBlocked"),
                    history(plays = 20, lastPlayedMs = now - 100 * day, burstPlays = 5, burstStartMs = now - 101 * day),
                ),
            )
        brain.blockedArtists.add("UCBlocked")

        var avoid = emptySet<String>()
        val picks = ArrayList<String>()
        repeat(3) {
            val pick = MusicBrainDiscovery.surprisePick(brain, now, avoid, Random(7))
            assertNotNull(pick)
            picks += pick!!
            avoid += pick
        }

        assertEquals(3, picks.toSet().size)
        assertTrue(picks.containsAll(listOf("a", "b", "c")))
        assertFalse("recent" in picks)
        assertFalse("blocked" in picks)
        assertTrue(MusicBrainDiscovery.surprisePick(brain, now, allTracks, Random(7)) != null)
        assertNull(MusicBrainDiscovery.surprisePick(MusicBrain(), now, emptySet(), Random(7)))
    }

    @Test
    fun emptyHistoryShowsSurpriseMeWithoutForgottenObsessions() {
        var surpriseClicks = 0

        composeRule.setContent {
            Feed(
                uiState = MusicUiState(),
                onSurpriseMe = { surpriseClicks++ },
            )
        }

        composeRule.onNodeWithText("Forgotten obsessions").assertDoesNotExist()
        composeRule.onNodeWithText("Surprise me").assertExists()
        composeRule.onNodeWithText("An unexpected song from your taste and listening history").assertExists()
        repeat(3) {
            composeRule.onNodeWithText("Surprise me").performClick()
        }
        composeRule.waitForIdle()
        assertEquals(3, surpriseClicks)
    }

    @Test
    fun forgottenShelfShowsReasonsAndOpensSelectedTrackFromShelf() {
        val tracks =
            listOf(
                forgotten(
                    id = "burst",
                    title = "Bohemian Rhapsody",
                    artist = "Queen",
                    history = history(plays = 5, lastPlayedMs = 1_707_595_680_000L, burstPlays = 5, burstStartMs = 1_707_595_200_000L),
                ),
                forgotten(
                    id = "flat",
                    title = "Take on Me",
                    artist = "a-ha",
                    history = history(plays = 4, lastPlayedMs = 1_693_591_200_000L, burstPlays = 1, burstStartMs = 1_685_642_400_000L),
                ),
            )
        var clickedTrack: MusicTrack? = null
        var clickedQueue: List<MusicTrack> = emptyList()
        var clickedFrom: String? = null

        composeRule.setContent {
            Feed(
                uiState = MusicUiState(forgottenObsessionTracks = tracks),
                onSongClick = { track, queue, source ->
                    clickedTrack = track
                    clickedQueue = queue
                    clickedFrom = source
                },
            )
        }

        composeRule.onNodeWithText("Forgotten obsessions").assertExists()
        composeRule.onNodeWithText("Songs you used to play a lot and haven't played in a while").assertExists()
        composeRule.onNodeWithText("5 plays · 5 in one week · last played", substring = true).assertExists()
        composeRule.onNodeWithText("4 plays · last played", substring = true).assertExists()

        composeRule.onNodeWithText("Bohemian Rhapsody").performClick()
        composeRule.waitForIdle()

        assertEquals("burst", clickedTrack?.videoId)
        assertEquals(listOf("burst", "flat"), clickedQueue.map { it.videoId })
        assertEquals("forgotten_obsessions", clickedFrom)
    }

    private fun forgotten(
        id: String,
        title: String,
        artist: String,
        history: MusicTrackHistory,
    ) = ForgottenObsessionTrack(
        track =
            MusicTrack(
                videoId = id,
                title = title,
                artist = artist,
                thumbnailUrl = "",
                duration = 180,
            ),
        history = history,
    )

    private val allTracks = setOf("a", "b", "c", "recent", "blocked")

    @Composable
    private fun Feed(
        uiState: MusicUiState,
        onSongClick: (MusicTrack, List<MusicTrack>, String?) -> Unit = { _, _, _ -> },
        onSurpriseMe: () -> Unit = {},
    ) {
        val gridState = rememberLazyGridState()
        MaterialTheme {
            LazyColumn {
                musicHomeFeed(
                    uiState = uiState,
                    sectionOrder = HomeSectionType.values().toList(),
                    quickPickTracks = emptyList(),
                    speedDialTracks = emptyList(),
                    popularArtists = emptyList(),
                    library = MusicHomeLibrary(),
                    quickPicksGridState = gridState,
                    onSongClick = onSongClick,
                    onVideoClick = {},
                    onArtistClick = {},
                    onAlbumClick = {},
                    onMoodsClick = {},
                    onChipToggle = {},
                    onTrackMenu = {},
                    onSurpriseMe = onSurpriseMe,
                    onCollectionMenu = {},
                    onLoadMore = {},
                    onChipRetry = {},
                    onChipLoadMore = {},
                )
            }
        }
    }
}
