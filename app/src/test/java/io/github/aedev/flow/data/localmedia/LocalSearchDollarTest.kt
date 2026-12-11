package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalSearchDollarTest {
    @Test
    fun `a plain s finds a stylized dollar sign`() {
        assertThat(localMatchRank("asap rocky", listOf("A\$AP Rocky"))).isEqualTo(0)
        assertThat(localMatchRank("kesha", listOf("Ke\$ha"))).isEqualTo(0)
        assertThat(localMatchRank("ty dolla sign", listOf("Ty Dolla \$ign"))).isEqualTo(0)
    }

    @Test
    fun `a dollar sign in the query finds the plain spelling`() {
        assertThat(localMatchRank("a\$ap", listOf("ASAP Rocky"))).isEqualTo(1)
    }

    @Test
    fun `the library search finds a dollar artist typed plainly`() {
        val library =
            LocalMusicLibrary.fromSongs(
                listOf(song(title = "Tropical", artist = "A\$AP Rocky")),
            )

        val results = searchLocalMusic(library, "tropical asap rocky")

        assertThat(results.songs.map { it.title }).containsExactly("Tropical")
    }

    private fun song(
        title: String,
        artist: String,
    ): LocalSong =
        LocalSong(
            item =
                LocalMediaItem(
                    id = 1L,
                    isVideo = false,
                    contentUri = "",
                    title = title,
                    fileName = "$title.flac",
                    durationMs = 1_000L,
                    sizeBytes = 1L,
                    dateAddedMs = 0L,
                    folderName = "Folder",
                    path = "Music/Folder/",
                    artist = artist,
                    album = title,
                ),
            metadata = LocalSongMetadata(albumArtist = artist),
        )
}
