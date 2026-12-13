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
import io.github.aedev.flow.ui.components.music.sheet.DownloadSlotAction
import io.github.aedev.flow.ui.components.music.sheet.downloadSlotAction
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
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicPlayerTrackActionsRemoveDownloadTest {
    private val dispatcher = StandardTestDispatcher()
    private val context: Context = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)

    private fun track(id: String) = MusicTrack(videoId = id, title = "Song $id", artist = "Artist", thumbnailUrl = "", duration = 200)

    private val freshYouTube = track("ytFresh8")
    private val downloadedYouTube = track("ytDownloaded8")
    private val localFile = track("local_8")
    private val soundCloud = track("soundcloud_8")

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
    fun `downloaded YouTube track removes its download once`() =
        runTest(dispatcher) {
            actions().removeDownloadTrack(downloadedYouTube)
            advanceUntilIdle()

            coVerify(exactly = 1) { downloadManager.deleteDownload(downloadedYouTube.videoId) }
            coVerify(exactly = 0) { downloadManager.downloadTrack(any()) }
        }

    @Test
    fun `fresh YouTube track still downloads`() =
        runTest(dispatcher) {
            actions().downloadTrack(freshYouTube)
            advanceUntilIdle()

            coVerify(exactly = 1) { downloadManager.downloadTrack(freshYouTube) }
            coVerify(exactly = 0) { downloadManager.deleteDownload(any()) }
        }

    @Test
    fun `off-YouTube tracks passed to remove do nothing`() =
        runTest(dispatcher) {
            actions().removeDownloadTrack(localFile)
            actions().removeDownloadTrack(soundCloud)
            advanceUntilIdle()

            coVerify(exactly = 0) { downloadManager.deleteDownload(any()) }
            coVerify(exactly = 0) { downloadManager.downloadTrack(any()) }
        }

    @Test
    fun `not-downloaded YouTube track passed to remove removes nothing`() =
        runTest(dispatcher) {
            actions().removeDownloadTrack(freshYouTube)
            advanceUntilIdle()

            coVerify(exactly = 0) { downloadManager.deleteDownload(any()) }
        }

    @Test
    fun `download slot hides, downloads and offers removal by state`() {
        assertEquals(DownloadSlotAction.Hidden, downloadSlotAction(canDownload = false, isDownloaded = true))
        assertEquals(DownloadSlotAction.Hidden, downloadSlotAction(canDownload = false, isDownloaded = false))
        assertEquals(DownloadSlotAction.RemoveDownload, downloadSlotAction(canDownload = true, isDownloaded = true))
        assertEquals(DownloadSlotAction.Download, downloadSlotAction(canDownload = true, isDownloaded = false))
    }
}
