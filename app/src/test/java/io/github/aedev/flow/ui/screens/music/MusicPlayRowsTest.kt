package io.github.aedev.flow.ui.screens.music

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.PlaybackTarget
import io.github.aedev.flow.player.RemotePlayer
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * ULTRA-019: the list as shown is the queue whichever row starts it, each row plays from its own
 * copy, a given start position, zero included, is where the song starts, and the driven device
 * either gets the whole list by id or none of it.
 */
class MusicPlayRowsTest {
    private val deviceFile = track("local_1")
    private val download = track("v1")
    private val streamed = track("v2")

    private val deviceUri = mockk<Uri>(name = "content://media/external/audio/media/1")
    private val downloadUri = mockk<Uri>(name = "file:///Music/Flow/v1.m4a")
    private val feedUri = mockk<Uri>(name = "https://feeds.example/ep.mp3")

    private fun track(id: String) = MusicTrack(videoId = id, title = id, artist = "Artist", thumbnailUrl = "", duration = 200)

    private fun device(id: String): Uri? = deviceUri.takeIf { id == deviceFile.videoId }

    @Test
    fun `playing from a device row keeps downloads in the queue with their file uris`() {
        val shown = listOf(deviceFile, download)

        val queue = startQueue(lead = deviceFile, queue = shown)
        val uris = rowUris(queue, this::device, direct = emptyMap(), downloaded = mapOf(download.videoId to downloadUri))

        assertThat(queue.map { it.videoId }).containsExactly("local_1", "v1").inOrder()
        assertThat(uris).containsExactly("local_1", deviceUri, "v1", downloadUri)
    }

    @Test
    fun `playing from a download row keeps device files with their content uris`() {
        val shown = listOf(deviceFile, download)

        val queue = startQueue(lead = download, queue = shown)
        val uris = rowUris(queue, this::device, direct = emptyMap(), downloaded = mapOf(download.videoId to downloadUri))

        assertThat(queue.map { it.videoId }).containsExactly("local_1", "v1").inOrder()
        assertThat(uris).containsExactly("local_1", deviceUri, "v1", downloadUri)
    }

    @Test
    fun `a streamed row keeps its place and streams`() {
        val shown = listOf(deviceFile, streamed, download)

        val queue = startQueue(lead = deviceFile, queue = shown)
        val uris = rowUris(queue, this::device, direct = emptyMap(), downloaded = mapOf(download.videoId to downloadUri))

        assertThat(queue.map { it.videoId }).containsExactly("local_1", "v2", "v1").inOrder()
        assertThat(uris).doesNotContainKey("v2")
    }

    @Test
    fun `a shuffled list keeps every row`() {
        val shown = listOf(deviceFile, download, streamed).shuffled(kotlin.random.Random(7))

        val queue = startQueue(lead = shown.first(), queue = shown)

        assertThat(queue).containsExactlyElementsIn(shown).inOrder()
    }

    @Test
    fun `a download wins over a feed episode's own address`() {
        val uris = rowUris(listOf(download), this::device, direct = mapOf("v1" to feedUri), downloaded = mapOf("v1" to downloadUri))

        assertThat(uris).containsExactly("v1", downloadUri)
    }

    @Test
    fun `with no list the song plays alone`() {
        assertThat(startQueue(lead = deviceFile, queue = emptyList())).containsExactly(deviceFile)
    }

    @Test
    fun `a given start of zero is honored`() =
        runTest {
            var askedSaved = false

            val start =
                startAt(0L) {
                    askedSaved = true
                    45_000L
                }

            assertThat(start).isEqualTo(0L)
            assertThat(askedSaved).isFalse()
        }

    @Test
    fun `a given start of 45 seconds is honored`() =
        runTest {
            assertThat(startAt(45_000L) { 0L }).isEqualTo(45_000L)
        }

    @Test
    fun `with no given start the saved place is used`() =
        runTest {
            assertThat(startAt(null) { 45_000L }).isEqualTo(45_000L)
        }

    @Test
    fun `a remote-only list is handed to the driven device whole, starting at the tapped row`() {
        val remote = mockk<RemotePlayer>(relaxed = true)
        PlaybackTarget.remote = remote
        try {
            val shown = listOf(streamed, download)

            val taken = handoffToTarget(lead = download, queue = shown, leadIsExternal = false)

            assertThat(taken).isTrue()
            verify { remote.play(listOf("v2", "v1"), 1, true) }
        } finally {
            PlaybackTarget.remote = null
        }
    }

    @Test
    fun `a list with this device's files plays here and releases the driven device`() {
        val remote = mockk<RemotePlayer>(relaxed = true)
        PlaybackTarget.remote = remote
        try {
            val taken = handoffToTarget(lead = download, queue = listOf(deviceFile, download), leadIsExternal = false)

            assertThat(taken).isFalse()
            verify { remote.release() }
            verify(exactly = 0) { remote.play(any(), any(), any()) }
        } finally {
            PlaybackTarget.remote = null
        }
    }

    @Test
    fun `an external lead plays here and keeps the driven device`() {
        val remote = mockk<RemotePlayer>(relaxed = true)
        PlaybackTarget.remote = remote
        try {
            val taken = handoffToTarget(lead = streamed, queue = listOf(deviceFile, streamed), leadIsExternal = true)

            assertThat(taken).isFalse()
            verify(exactly = 0) { remote.play(any(), any(), any()) }
            verify(exactly = 0) { remote.release() }
        } finally {
            PlaybackTarget.remote = null
        }
    }

    @Test
    fun `with no driven device the play stays here`() {
        PlaybackTarget.remote = null

        val taken = handoffToTarget(lead = download, queue = listOf(streamed, download), leadIsExternal = false)

        assertThat(taken).isFalse()
    }

    @Test
    fun `with no list the tapped song alone is handed over`() {
        val remote = mockk<RemotePlayer>(relaxed = true)
        PlaybackTarget.remote = remote
        try {
            val taken = handoffToTarget(lead = download, queue = emptyList(), leadIsExternal = false)

            assertThat(taken).isTrue()
            verify { remote.play(listOf("v1"), 0, true) }
        } finally {
            PlaybackTarget.remote = null
        }
    }
}
