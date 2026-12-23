package io.github.aedev.flow.data.local

import io.github.aedev.flow.data.local.dao.PlaylistDao
import io.github.aedev.flow.data.local.entity.PlaylistEntity
import io.github.aedev.flow.data.local.entity.PlaylistVideoCrossRef
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Restoring a backup never takes away what a playlist gained since; it only puts back what the backup had besides. */
class RestorePlaylistsMergeTest {
    private fun playlist(id: String) =
        PlaylistEntity(id = id, name = id, description = "", thumbnailUrl = "", isPrivate = true, createdAt = 0L)

    @Test
    fun `a playlist still here keeps its row and gets back only the entries it lacks`() =
        runTest {
            val dao = mockk<PlaylistDao>(relaxed = true)
            coEvery { dao.getPlaylist("wl") } returns playlist("wl")
            coEvery { dao.getVideoIdsInPlaylist("wl") } returns listOf("new1", "kept")
            val backedUp =
                listOf(
                    PlaylistVideoCrossRef("wl", "kept", position = 1L, addedAt = 1L),
                    PlaylistVideoCrossRef("wl", "removed", position = 2L, addedAt = 2L),
                )

            restorePlaylists(dao, listOf(playlist("wl")), backedUp)

            coVerify(exactly = 0) { dao.insertPlaylist(any()) }
            coVerify(exactly = 0) { dao.insertPlaylistRow(any()) }
            coVerify(exactly = 1) { dao.restorePlaylistVideos(listOf(backedUp[1])) }
            coVerify(exactly = 0) { dao.insertPlaylistVideoCrossRef(any()) }
        }

    @Test
    fun `a playlist that is gone comes back as the backup had it`() =
        runTest {
            val dao = mockk<PlaylistDao>(relaxed = true)
            coEvery { dao.getPlaylist("gone") } returns null
            val entry = PlaylistVideoCrossRef("gone", "a", position = 0L, addedAt = 1L)

            restorePlaylists(dao, listOf(playlist("gone")), listOf(entry))

            coVerify(exactly = 1) { dao.insertPlaylist(playlist("gone")) }
            coVerify(exactly = 1) { dao.insertPlaylistVideoCrossRef(entry) }
        }
}
