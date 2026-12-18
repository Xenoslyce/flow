package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.VideoHistoryEntry
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.localmedia.LocalLibrary
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.OffYouTubeLikes
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.ui.components.shared.MediaKind
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalMediaSourceSwitchTest {
    private val testDispatcher = StandardTestDispatcher()

    private val repository: LocalMediaRepository =
        mockk(relaxed = true) {
            every { library } returns flowOf(LocalLibrary())
            every { refreshing } returns MutableStateFlow(false)
        }
    private val preferences: LocalMediaPreferences =
        mockk(relaxed = true) {
            every { settings } returns flowOf(LocalMediaSettings())
            every { repairBannerDismissedAt } returns flowOf(0)
        }
    private val downloads: DownloadManager =
        mockk(relaxed = true) { every { downloadedTracks } returns flowOf(emptyList()) }
    private val likedVideos: LikedVideosRepository =
        mockk(relaxed = true) { every { getAllLikedVideos() } returns flowOf(emptyList()) }
    private val viewHistory: ViewHistory =
        mockk(relaxed = true) { every { getLocalHistoryFlow() } returns flowOf(emptyList<VideoHistoryEntry>()) }

    private lateinit var viewModel: LocalMediaViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        viewModel =
            LocalMediaViewModel(
                repository = repository,
                preferences = preferences,
                downloads = downloads,
                likedVideos = likedVideos,
                playlists = mockk(relaxed = true),
                viewHistory = viewHistory,
                brain = mockk<MusicBrainEngine>(relaxed = true),
                stations = mockk<StationEngine>(relaxed = true),
                offYouTubeLikes = mockk<OffYouTubeLikes>(relaxed = true),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `switching the music source to downloads clears the open album detail`() {
        viewModel.openArtist("artist-key")
        viewModel.openAlbum("album-key")
        viewModel.openGenre("genre-key")
        viewModel.openFolder("folder-id")

        viewModel.selectMusicSource(LocalMusicSource.DOWNLOADS)

        val chosen = viewModel.chosen.value
        assertThat(chosen.musicSource).isEqualTo(LocalMusicSource.DOWNLOADS)
        assertThat(chosen.view).isEqualTo(LocalView.ALL)
        assertThat(chosen.openFolderId).isNull()
        assertThat(chosen.openArtistKey).isNull()
        assertThat(chosen.openAlbumKey).isNull()
        assertThat(chosen.openGenreKey).isNull()
    }

    @Test
    fun `switching the music source to mixed clears open details and keeps kind and filters`() {
        viewModel.selectKind(MediaKind.Music)
        viewModel.updateFilters { it.copy(query = "abba") }
        viewModel.openArtist("artist-key")
        viewModel.openAlbum("album-key")
        viewModel.openGenre("genre-key")

        viewModel.selectMusicSource(LocalMusicSource.MIXED)

        val chosen = viewModel.chosen.value
        assertThat(chosen.musicSource).isEqualTo(LocalMusicSource.MIXED)
        assertThat(chosen.view).isEqualTo(LocalView.ALL)
        assertThat(chosen.openArtistKey).isNull()
        assertThat(chosen.openAlbumKey).isNull()
        assertThat(chosen.openGenreKey).isNull()
        assertThat(chosen.kind).isEqualTo(MediaKind.Music)
        assertThat(chosen.filters.query).isEqualTo("abba")
    }
}
