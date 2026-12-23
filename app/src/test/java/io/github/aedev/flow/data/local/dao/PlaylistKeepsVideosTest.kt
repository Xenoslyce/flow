package io.github.aedev.flow.data.local.dao

import io.github.aedev.flow.data.local.entity.PlaylistVideoCrossRef
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Undo never overwrites a video that took the restored one's place, and a reorder never hits a row it leaves out. */
class PlaylistKeepsVideosTest {
    private fun dao() = mockk<PlaylistDao>(relaxed = true)

    @Test
    fun `undo puts a video after the last one when another video took its place`() =
        runTest {
            val dao = dao()
            coEvery { dao.restorePlaylistVideos(any()) } answers { callOriginal() }
            coEvery { dao.videoIdAtPosition("p", 2L) } returns "d"
            coEvery { dao.getMaxPlaylistPosition("p") } returns 2L
            val removed = PlaylistVideoCrossRef("p", "c", position = 2L, addedAt = 10L)

            dao.restorePlaylistVideos(listOf(removed))

            coVerify(exactly = 1) { dao.insertPlaylistVideoCrossRef(removed.copy(position = 3L)) }
            coVerify(exactly = 0) { dao.insertPlaylistVideoCrossRef(removed) }
        }

    @Test
    fun `undo puts a video back in its own place when that place is free`() =
        runTest {
            val dao = dao()
            coEvery { dao.restorePlaylistVideos(any()) } answers { callOriginal() }
            coEvery { dao.videoIdAtPosition("p", 2L) } returns null
            val removed = PlaylistVideoCrossRef("p", "c", position = 2L, addedAt = 10L)

            dao.restorePlaylistVideos(listOf(removed))

            coVerify(exactly = 1) { dao.insertPlaylistVideoCrossRef(removed) }
        }

    @Test
    fun `a row the order leaves out steps aside before a listed row takes its place`() =
        runTest {
            val dao = dao()
            coEvery { dao.reorderPlaylistVideos(any(), any()) } answers { callOriginal() }
            // Watch Later: videos at negative positions, a music row at 1 that its page does not list.
            coEvery { dao.getPlaylistVideoPositions("p") } returns
                listOf(PlaylistVideoPosition("v1", -100L), PlaylistVideoPosition("v2", -50L), PlaylistVideoPosition("m", 1L))

            dao.reorderPlaylistVideos("p", listOf("v2", "v1"))

            coVerifyOrder {
                dao.updatePlaylistVideoPositionAt("p", 1L, 2L)
                dao.updatePlaylistVideoPositionAt("p", -50L, Long.MIN_VALUE - 50L)
            }
        }
}
