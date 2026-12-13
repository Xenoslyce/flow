package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalArtist
import io.github.aedev.flow.data.localmedia.LocalGenre
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.shared.MediaKind
import org.junit.Test

class LocalSelectionStateTest {
    private fun item(id: Long) =
        LocalMediaItem(
            id = id,
            isVideo = false,
            contentUri = "content://media/external/audio/media/$id",
            title = "Song $id",
            durationMs = 1_000,
            sizeBytes = 10,
            dateAddedMs = 0,
        )

    private fun deviceEntry(id: Long) = entry(id = item(id).mediaId, localItem = item(id))

    private fun downloadEntry(id: String) = entry(id = id, localItem = null)

    private fun entry(
        id: String,
        localItem: LocalMediaItem?,
    ) = LocalMusicEntry(
        id = id,
        track = MusicTrack(videoId = id, title = "Song $id", artist = "", thumbnailUrl = "", duration = 1),
        title = "Song $id",
        artist = "",
        album = "",
        folderName = "",
        fileName = "",
        durationMs = 1_000,
        sizeBytes = 10,
        dateAddedMs = 0,
        artworkUri = null,
        trackNumber = 0,
        localItem = localItem,
        liked = false,
    )

    @Test
    fun `pruned selection keeps only ids still in the list`() {
        assertThat(prunedSelection(setOf("a", "stale", "b"), listOf("a", "b", "c")))
            .containsExactly("a", "b")
        assertThat(prunedSelection(emptySet(), listOf("a"))).isEmpty()
        assertThat(prunedSelection(setOf("a"), emptyList())).isEmpty()
    }

    @Test
    fun `pruned selection is empty when every id is stale`() {
        assertThat(prunedSelection(setOf("gone1", "gone2"), listOf("here"))).isEmpty()
    }

    @Test
    fun `device subset excludes downloads and follows list order`() {
        val entries = listOf(deviceEntry(1), downloadEntry("dl1"), deviceEntry(2), downloadEntry("dl2"))
        val selected = setOf("dl2", item(2).mediaId, "stale", "dl1", item(1).mediaId)
        assertThat(selectedDeviceFiles(entries, selected).map { it.mediaId })
            .containsExactly(item(1).mediaId, item(2).mediaId)
            .inOrder()
        assertThat(selectedMusicEntries(entries, selected).map { it.id })
            .containsExactly(item(1).mediaId, "dl1", item(2).mediaId, "dl2")
            .inOrder()
    }

    @Test
    fun `selected video files follow list order`() {
        val items = listOf(item(1), item(2), item(3))
        val selected = setOf(item(3).mediaId, item(1).mediaId)
        assertThat(selectedVideoFiles(items, selected).map { it.mediaId })
            .containsExactly(item(1).mediaId, item(3).mediaId)
            .inOrder()
    }

    private fun state(
        kind: MediaKind = MediaKind.Videos,
        view: LocalView = LocalView.ALL,
        query: String = "",
        hasItems: Boolean = true,
        openArtist: LocalArtist? = null,
        openAlbum: LocalAlbum? = null,
        openGenre: LocalGenre? = null,
    ) = LocalMediaUiState(
        selection =
            LocalMediaSelection(
                kind = kind,
                view = view,
                filters = LocalFilters(query = query),
            ),
        items = if (hasItems) listOf(item(1)) else emptyList(),
        musicEntries = if (hasItems) listOf(deviceEntry(1)) else emptyList(),
        openArtist = openArtist,
        openAlbum = openAlbum,
        openGenre = openGenre,
    )

    @Test
    fun `selection entry needs the ALL list, items and access`() {
        assertThat(canEnterSelection(state(), hasAccess = true)).isTrue()
        assertThat(canEnterSelection(state(kind = MediaKind.Music), hasAccess = true)).isTrue()
        assertThat(canEnterSelection(state(), hasAccess = false)).isFalse()
        assertThat(canEnterSelection(state(hasItems = false), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(kind = MediaKind.Music, hasItems = false), hasAccess = true)).isFalse()
    }

    @Test
    fun `selection entry is closed in hierarchy views and open details`() {
        assertThat(canEnterSelection(state(view = LocalView.FOLDERS), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(view = LocalView.ARTISTS), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(view = LocalView.ALBUMS), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(view = LocalView.GENRES), hasAccess = true)).isFalse()
        val artist = LocalArtist(key = "a", name = "A", songs = emptyList())
        val album = LocalAlbum(key = "a", title = "T", artist = "A", artistKey = "a", year = null, songs = emptyList())
        val genre = LocalGenre(key = "g", name = "G", songs = emptyList())
        assertThat(canEnterSelection(state(openArtist = artist), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(openAlbum = album), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(openGenre = genre), hasAccess = true)).isFalse()
    }

    @Test
    fun `selection entry is closed for music search but open for video search`() {
        assertThat(canEnterSelection(state(kind = MediaKind.Music, query = "song"), hasAccess = true)).isFalse()
        assertThat(canEnterSelection(state(kind = MediaKind.Music, query = "  "), hasAccess = true)).isTrue()
        assertThat(canEnterSelection(state(query = "clip"), hasAccess = true)).isTrue()
    }
}
