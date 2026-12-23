package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.LocalSongMetadata
import org.junit.Test

/** A device copy tagged with more than one edition marker, or a dashed edition, still counts as a copy. */
class DeviceCopiesEditionTest {
    @Test
    fun `stacked and dashed editions come off`() {
        val albums =
            LocalMusicLibrary
                .fromSongs(
                    listOf(
                        song(1, "A", album = "Whole Lotta Red (Deluxe) [Explicit]", path = "a/"),
                        song(2, "B", album = "Whole Lotta Red - Deluxe Edition", path = "b/"),
                        song(3, "C", album = "Whole Lotta Red - Live in Atlanta", path = "c/"),
                    ),
                ).albums

        val copies = deviceCopies(albums, "Whole Lotta Red", "Playboi Carti")

        assertThat(copies.map { it.title })
            .containsExactly("Whole Lotta Red (Deluxe) [Explicit]", "Whole Lotta Red - Deluxe Edition")
    }

    private fun song(
        id: Long,
        title: String,
        album: String,
        path: String,
    ): LocalSong =
        LocalSong(
            item =
                LocalMediaItem(
                    id = id,
                    isVideo = false,
                    contentUri = "",
                    title = title,
                    fileName = "$title.flac",
                    durationMs = 1_000L,
                    sizeBytes = 1L,
                    dateAddedMs = 0L,
                    folderName = path.trimEnd('/'),
                    path = path,
                    artist = "Playboi Carti",
                    album = album,
                    track = 0,
                ),
            metadata = LocalSongMetadata(albumArtist = "Playboi Carti"),
        )
}
