package io.github.aedev.flow.ui.screens.music

import android.app.Application
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.model.MusicTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ULTRA-019: the device reads behind [rowUris], with the real media and file addresses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MusicPlayRowsDeviceTest {
    private val downloads = mockk<DownloadManager>()
    private val playStart = MusicPlayStart(downloads, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

    private fun track(
        id: String,
        sourceUrl: String = "",
    ) = MusicTrack(videoId = id, title = id, artist = "Artist", thumbnailUrl = "", duration = 200, sourceUrl = sourceUrl)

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
}
