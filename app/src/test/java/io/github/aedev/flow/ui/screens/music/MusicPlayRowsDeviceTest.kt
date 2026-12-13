package io.github.aedev.flow.ui.screens.music

import android.app.Application
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.model.MusicTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ULTRA-019: the device reads behind [rowUris], with the real media and file addresses, and the
 * two play calls hand the player exactly what the ViewModel asked for. An unset history or
 * preference mock makes any saved-place read fail the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MusicPlayRowsDeviceTest {
    private val downloads = mockk<DownloadManager>()
    private val playStart = MusicPlayStart(downloads, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

    private fun track(
        id: String,
        sourceUrl: String = "",
        duration: Int = 200,
    ) = MusicTrack(videoId = id, title = id, artist = "Artist", thumbnailUrl = "", duration = duration, sourceUrl = sourceUrl)

    @Test
    fun `each row resolves by its own identity`() =
        runTest {
            coEvery { downloads.getDownloadedTrackPath("v1") } returns "/storage/emulated/0/Music/Flow/v1.m4a"
            coEvery { downloads.getDownloadedTrackPath("v2") } returns null
            coEvery { downloads.getDownloadedTrackPath("ep1") } returns null
            val rows =
                listOf(
                    track("local_42"),
                    track("v1"),
                    track("v2"),
                    track("ep1", sourceUrl = "https://feeds.example/ep1.mp3"),
                )

            val uris = playStart.rowUris(rows)

            assertThat(uris["local_42"]).isEqualTo(Uri.parse("content://media/external/audio/media/42"))
            assertThat(uris["v1"]).isEqualTo(Uri.parse("file:///storage/emulated/0/Music/Flow/v1.m4a"))
            assertThat(uris).doesNotContainKey("v2")
            assertThat(uris["ep1"]).isEqualTo(Uri.parse("https://feeds.example/ep1.mp3"))
        }

    @Test
    fun `a device file is never looked up as a download`() =
        runTest {
            val uris = playStart.rowUris(listOf(track("local_1"), track("local_2")))

            assertThat(uris.keys).containsExactly("local_1", "local_2")
            coVerify(exactly = 0) { downloads.getDownloadedTrackPath(any()) }
        }

    @Test
    fun `a row listed twice is looked up once`() =
        runTest {
            coEvery { downloads.getDownloadedTrackPath("v1") } returns "/music/v1.m4a"

            playStart.rowUris(listOf(track("v1"), track("v1")))

            coVerify(exactly = 1) { downloads.getDownloadedTrackPath("v1") }
        }

    @Test
    fun `the local call hands the player the shown list, every row's copy, and an explicit zero start`() =
        runTest {
            val viewHistory = mockk<ViewHistory>()
            val preferences = mockk<PlayerPreferences>()
            coEvery { downloads.getDownloadedTrackPath("v1") } returns "/Music/Flow/v1.m4a"
            val lead = track("local_1")
            val playStart = MusicPlayStart(downloads, viewHistory, preferences, mockk(relaxed = true))

            val call = localPlayCall(playStart, lead, listOf(lead, track("v1")), startPositionMs = 0L)

            assertThat(call.audioUrl).isEqualTo("content://media/external/audio/media/1")
            assertThat(call.queue.map { it.videoId }).containsExactly("local_1", "v1").inOrder()
            assertThat(call.localUriOverrides["local_1"]).isEqualTo(Uri.parse("content://media/external/audio/media/1"))
            assertThat(call.localUriOverrides["v1"]).isEqualTo(Uri.parse("file:///Music/Flow/v1.m4a"))
            assertThat(call.startPositionMs).isEqualTo(0L)
        }

    @Test
    fun `the local call hands the saved place when no start is given`() =
        runTest {
            val viewHistory = mockk<ViewHistory>()
            val preferences = mockk<PlayerPreferences>()
            every { preferences.musicResumeLongTracks } returns flowOf(true)
            coEvery { viewHistory.getSavedPosition("local_1") } returns 45_000L
            // Only a long track resumes: the policy starts songs over (MusicResumePolicy).
            val lead = track("local_1", duration = 601)
            val playStart = MusicPlayStart(downloads, viewHistory, preferences, mockk(relaxed = true))

            val call = localPlayCall(playStart, lead, listOf(lead), startPositionMs = null)

            assertThat(call.startPositionMs).isEqualTo(45_000L)
        }

    @Test
    fun `the stream call hands the lead its stream id and an explicit zero start`() =
        runTest {
            val viewHistory = mockk<ViewHistory>()
            val preferences = mockk<PlayerPreferences>()
            coEvery { downloads.getDownloadedTrackPath("v1") } returns null
            val lead = track("v1")
            val playStart = MusicPlayStart(downloads, viewHistory, preferences, mockk(relaxed = true))

            val call = streamPlayCall(playStart, lead, listOf(track("local_1"), lead), startPositionMs = 0L)

            assertThat(call.audioUrl).isEqualTo("music://v1")
            assertThat(call.startPositionMs).isEqualTo(0L)
            assertThat(call.localUriOverrides).doesNotContainKey("v1")
            assertThat(call.localUriOverrides["local_1"]).isEqualTo(Uri.parse("content://media/external/audio/media/1"))
        }

    @Test
    fun `the stream call hands the saved place when no start is given`() =
        runTest {
            val viewHistory = mockk<ViewHistory>()
            val preferences = mockk<PlayerPreferences>()
            every { preferences.musicResumeLongTracks } returns flowOf(true)
            coEvery { viewHistory.getSavedPosition("v1") } returns 45_000L
            coEvery { downloads.getDownloadedTrackPath("v1") } returns null
            // Only a long track resumes: the policy starts songs over (MusicResumePolicy).
            val lead = track("v1", duration = 601)
            val playStart = MusicPlayStart(downloads, viewHistory, preferences, mockk(relaxed = true))

            val call = streamPlayCall(playStart, lead, listOf(lead), startPositionMs = null)

            assertThat(call.startPositionMs).isEqualTo(45_000L)
        }
}
