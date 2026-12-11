package io.github.aedev.flow.data.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.entity.DownloadCollectionKind
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.video.downloader.collection.CollectionSpec
import io.github.aedev.flow.data.video.downloader.collection.DownloadedCollections
import io.github.aedev.flow.data.video.downloader.work.DownloadController
import io.github.aedev.flow.data.video.downloader.work.EnqueueOutcome
import io.github.aedev.flow.ui.screens.music.collection.finishedMessage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

/** Device files and SoundCloud or Bandcamp songs never reach the download queue, and the page says how many. */
class BackgroundDownloadQueuerLeftOutTest {
    private val controller =
        mockk<DownloadController>(relaxed = true).also {
            coEvery { it.enqueue(any(), any()) } returns
                EnqueueOutcome.QUEUED
        }
    private val collections =
        mockk<DownloadedCollections>(relaxed = true).also {
            coEvery { it.prepare(any(), any(), any(), any()) } answers { secondArg() }
        }
    private val queuer = BackgroundDownloadQueuer(controller, collections)

    private fun track(id: String) = MusicTrack(videoId = id, title = "Song $id", artist = "Artist", thumbnailUrl = "", duration = 200)

    private fun finished(id: String): DownloadBatch =
        runBlocking { withTimeout(TIMEOUT_MS) { queuer.batches.first { it[id]?.isFinished == true }.getValue(id) } }

    @Test
    fun `loose songs leave out device files and web songs`() {
        queuer.queueSongs("liked:1", listOf(track("a"), track("local_8522"), track("soundcloud_42"), track("bandcamp_1_2"), track("b")))

        val batch = finished("liked:1")

        assertThat(batch.total).isEqualTo(2)
        assertThat(batch.queued).isEqualTo(2)
        assertThat(batch.leftOut).isEqualTo(3)
        coVerify(exactly = 2) { controller.enqueue(any(), any()) }
        coVerify(exactly = 0) { controller.enqueue(match { it.videoId.startsWith("local_") }, any()) }
    }

    @Test
    fun `a collection keeps device files out of its folder and its list`() {
        val ids = slot<List<String>>()
        coEvery { collections.prepare(any(), capture(ids), any(), any()) } answers { secondArg() }
        val spec = CollectionSpec(id = "LM", kind = DownloadCollectionKind.MUSIC_PLAYLIST, title = "Liked music", ownPlaylist = true)

        queuer.queueCollectionSongs(spec, listOf(track("a"), track("local_16091"), track("b")), complete = true)

        val batch = finished("LM")
        assertThat(ids.captured).containsExactly("a", "b").inOrder()
        assertThat(batch.queued).isEqualTo(2)
        assertThat(batch.leftOut).isEqualTo(1)
    }

    @Test
    fun `only device files still finish, so the page can say why nothing was queued`() {
        queuer.queueSongs("liked:2", listOf(track("local_1"), track("local_2")))

        val batch = finished("liked:2")

        assertThat(batch.total).isEqualTo(0)
        assertThat(batch.leftOut).isEqualTo(2)
        coVerify(exactly = 0) { controller.enqueue(any(), any()) }
        assertThat(finishedMessage(batch).pluralRes).isEqualTo(R.plurals.songs_download_nothing_new_left_out)
        assertThat(finishedMessage(batch).args).containsExactly(2)
    }

    @Test
    fun `the finished message names what was queued and what was left out`() {
        val both = DownloadBatch("p", total = 3, processed = 3, queued = 3, leftOut = 2)
        val queuedOnly = both.copy(leftOut = 0)
        val nothing = DownloadBatch("p", total = 1, processed = 1, skipped = 1)

        assertThat(finishedMessage(both).pluralRes).isEqualTo(R.plurals.songs_download_queued_left_out)
        assertThat(finishedMessage(both).args).containsExactly(3, 2).inOrder()
        assertThat(finishedMessage(queuedOnly).pluralRes).isEqualTo(R.plurals.songs_download_queued)
        assertThat(finishedMessage(nothing).stringRes).isEqualTo(R.string.songs_download_nothing_new)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
