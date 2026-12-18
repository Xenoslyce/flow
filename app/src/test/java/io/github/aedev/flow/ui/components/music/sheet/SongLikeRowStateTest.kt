package io.github.aedev.flow.ui.components.music.sheet

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.scrobble.Scrobbler
import io.github.aedev.flow.ui.screens.music.MusicPlayerTrackActions
import io.github.aedev.flow.ui.screens.music.MusicPlayerUiState
import io.github.aedev.flow.utils.PerformanceDispatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test

/** The song sheet's Like row and the toggle behind it, for songs that are not the one playing. */
@OptIn(ExperimentalCoroutinesApi::class)
class SongLikeRowStateTest {
    private val dispatcher = StandardTestDispatcher()
    private val current = MusicTrack(videoId = "playing1", title = "Playing", artist = "Artist", thumbnailUrl = "", duration = 200)
    private val other = MusicTrack(videoId = "listed2", title = "Listed", artist = "Artist", thumbnailUrl = "", duration = 180)
    private val preferences: PlayerPreferences = mockk(relaxed = true)
    private val scrobbler: Scrobbler = mockk(relaxed = true)
    private val playlistRepository: PlaylistRepository = mockk(relaxed = true)
    private val likedVideosRepository: LikedVideosRepository = mockk(relaxed = true)

    @Before
    fun setUp() {
        mockkObject(PerformanceDispatcher)
        every { PerformanceDispatcher.diskIO } returns dispatcher
        every { preferences.autoDownloadLikedMusic } returns flowOf(false)
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun aLikedSongReadsUnlikeAndAnUnlikedOneReadsLike() {
        val liked = songLikeRowState(liked = true)
        val unliked = songLikeRowState(liked = false)

        assertThat(liked.labelRes).isEqualTo(R.string.unlike)
        assertThat(liked.liked).isTrue()
        assertThat(unliked.labelRes).isEqualTo(R.string.action_like)
        assertThat(unliked.liked).isFalse()
    }

    private fun actions(
        uiState: MutableStateFlow<MusicPlayerUiState>,
        onToggleLikeFailed: (() -> Unit)? = null,
    ): MusicPlayerTrackActions =
        MusicPlayerTrackActions(
            context = mockk<Context>(relaxed = true),
            scope = TestScope(dispatcher),
            uiState = uiState,
            playlistRepository = playlistRepository,
            likedVideosRepository = likedVideosRepository,
            downloadManager = mockk<DownloadManager>(relaxed = true),
            musicBrain = mockk<MusicBrainEngine>(relaxed = true),
            playerPreferences = preferences,
            scrobbler = scrobbler,
            onToggleLikeFailed = onToggleLikeFailed,
        )

    @Test
    fun likingAListedSongTogglesThatSongAndLeavesThePlayingSongAlone() =
        runTest(dispatcher) {
            val uiState = MutableStateFlow(MusicPlayerUiState(currentTrack = current, isLiked = false))
            coEvery { likedVideosRepository.toggleLike(other.videoId, any()) } returns true

            actions(uiState).toggleLike(other)
            advanceUntilIdle()

            coVerify(exactly = 1) { likedVideosRepository.toggleLike(other.videoId, any()) }
            coVerify(exactly = 0) { likedVideosRepository.toggleLike(current.videoId, any()) }
            coVerify(exactly = 1) { playlistRepository.addToFavorites(other) }
            verify(exactly = 1) { scrobbler.onLikeChanged(other, true) }
            assertThat(uiState.value.currentTrack).isEqualTo(current)
            assertThat(uiState.value.isLiked).isFalse()
        }

    @Test
    fun unlikingAListedSongThatIsLikedRemovesItFromFavorites() =
        runTest(dispatcher) {
            val uiState = MutableStateFlow(MusicPlayerUiState(currentTrack = current, isLiked = true))
            coEvery { likedVideosRepository.toggleLike(other.videoId, any()) } returns false

            actions(uiState).toggleLike(other)
            advanceUntilIdle()

            coVerify(exactly = 1) { playlistRepository.removeFromFavorites(other.videoId) }
            verify(exactly = 1) { scrobbler.onLikeChanged(other, false) }
            assertThat(uiState.value.isLiked).isTrue()
        }

    @Test
    fun aFailedListedSongToggleAnnouncesAndLeavesThePlayingSongAlone() =
        runTest(dispatcher) {
            val uiState = MutableStateFlow(MusicPlayerUiState(currentTrack = current, isLiked = true))
            coEvery { likedVideosRepository.toggleLike(other.videoId, any()) } throws RuntimeException("store down")
            var failed = false

            actions(uiState, onToggleLikeFailed = { failed = true }).toggleLike(other)
            advanceUntilIdle()

            assertThat(failed).isTrue()
            assertThat(uiState.value.isLiked).isTrue()
            coVerify(exactly = 0) { playlistRepository.addToFavorites(any()) }
            coVerify(exactly = 0) { playlistRepository.removeFromFavorites(any()) }
        }
}
