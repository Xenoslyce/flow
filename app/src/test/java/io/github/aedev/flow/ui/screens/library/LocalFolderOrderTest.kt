package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalLibrary
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.ui.components.shared.MediaKind
import org.junit.Test

class LocalFolderOrderTest {
    private fun song(
        id: Long,
        track: Int,
    ) = LocalMediaItem(
        id = id,
        isVideo = false,
        contentUri = "content://media/external/audio/media/$id",
        title = "Song $id",
        fileName = "$id.flac",
        durationMs = 200_000,
        sizeBytes = 10,
        dateAddedMs = id,
        folderId = "album",
        folderName = "Album",
        path = "Music/Album/",
        track = track,
    )

    // Added newest first would put 3 on top; the tags say 1, 2, 3.
    private val library = LocalLibrary(music = listOf(song(1, track = 3), song(2, track = 1), song(3, track = 2)))
    private val inFolder = LocalMediaSelection(kind = MediaKind.Music, view = LocalView.FOLDERS, openFolderId = "album")

    @Test
    fun `a music folder plays in track order by default`() {
        val state = buildState(library, LocalMediaSettings(), LocalPlayback(), inFolder, nowMs = 10)

        assertThat(state.items.map { it.id }).containsExactly(2L, 3L, 1L).inOrder()
    }

    @Test
    fun `a sort the viewer picked wins inside a music folder`() {
        val picked = inFolder.copy(filters = LocalFilters(sort = LocalSort.DATE_ADDED, sortPicked = true))

        val state = buildState(library, LocalMediaSettings(), LocalPlayback(), picked, nowMs = 10)

        assertThat(state.items.map { it.id }).containsExactly(3L, 2L, 1L).inOrder()
    }

    @Test
    fun `all songs keep the newest-first default`() {
        val all = LocalMediaSelection(kind = MediaKind.Music)

        val state = buildState(library, LocalMediaSettings(), LocalPlayback(), all, nowMs = 10)

        assertThat(state.items.map { it.id }).containsExactly(3L, 2L, 1L).inOrder()
    }
}
