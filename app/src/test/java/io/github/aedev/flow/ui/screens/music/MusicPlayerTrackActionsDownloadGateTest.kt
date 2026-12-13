package io.github.aedev.flow.ui.screens.music

import android.content.Context
import android.widget.Toast
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.scrobble.Scrobbler
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicPlayerTrackActionsDownloadGateTest {
    private val dispatcher = StandardTestDispatcher()
    private val context: Context = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)

    private fun track(id: String) = MusicTrack(videoId = id, title = "Song $id", artist = "Artist", thumbnailUrl = "", duration = 200)

    private val freshYouTube = track("ytFresh1")
    private val downloadedYouTube = track("ytDownloaded1")
    private val localFile = track("local_1")
    private val soundCloud = track("soundcloud_42")
    private val bandcamp = track("bandcamp_x_7")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkStatic(Toast::class)
        every { Toast.makeText(any<Context>(), any<CharSequence>(), any<Int>()) } returns mockk(relaxed = true)
        every { context.getString(any<Int>()) } returns "toast"
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun actions() =
        MusicPlayerTrackActions(
            context = context,
            scope = TestScope(dispatcher),
            uiState = MutableStateFlow(MusicPlayerUiState(downloadedTrackIds = setOf(downloadedYouTube.videoId))),
            playlistRepository = mockk<PlaylistRepository>(relaxed = true),
            likedVideosRepository = mockk<LikedVideosRepository>(relaxed = true),
            downloadManager = downloadManager,
            musicBrain = mockk<MusicBrainEngine>(relaxed = true),
            playerPreferences = mockk<PlayerPreferences>(relaxed = true),
            scrobbler = mockk<Scrobbler>(relaxed = true),
        )

    @Test
    fun `mixed list downloads only the fresh YouTube song`() =
        runTest(dispatcher) {
            actions().downloadTracks(listOf(freshYouTube, localFile, soundCloud, bandcamp, downloadedYouTube))
            advanceUntilIdle()

            coVerify(exactly = 1) { downloadManager.downloadTrack(freshYouTube) }
            coVerify(exactly = 1) { downloadManager.downloadTrack(any()) }
        }

    @Test
    fun `all off-YouTube list downloads nothing`() =
        runTest(dispatcher) {
            actions().downloadTracks(listOf(localFile, soundCloud, bandcamp))
            advanceUntilIdle()

            coVerify(exactly = 0) { downloadManager.downloadTrack(any()) }
        }

    @Test
    fun `single off-YouTube track downloads nothing`() =
        runTest(dispatcher) {
            actions().downloadTrack(localFile)
            advanceUntilIdle()

            coVerify(exactly = 0) { downloadManager.downloadTrack(any()) }
        }

    @Test
    fun `single fresh YouTube track still downloads`() =
        runTest(dispatcher) {
            actions().downloadTrack(freshYouTube)
            advanceUntilIdle()

            coVerify(exactly = 1) { downloadManager.downloadTrack(freshYouTube) }
        }
}
