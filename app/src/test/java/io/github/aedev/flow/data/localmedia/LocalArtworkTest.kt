package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalArtworkTest {
    @Test
    fun `the first cover big enough wins and the rest are never read`() {
        val read = mutableListOf<Int>()
        val covers = sequenceOf(200, 900, 1200, 4000).onEach { read += it }

        val chosen = largestCover(covers, targetPx = 800) { it }

        assertThat(chosen).isEqualTo(900)
        assertThat(read).containsExactly(200, 900).inOrder()
    }

    @Test
    fun `with none big enough the largest readable cover wins`() {
        assertThat(largestCover(sequenceOf(0, 300, 120), targetPx = 800) { it }).isEqualTo(300)
        assertThat(largestCover(sequenceOf(0, 0), targetPx = 800) { it }).isNull()
        assertThat(largestCover(emptySequence<Int>(), targetPx = 800) { it }).isNull()
    }

    @Test
    fun `covers load at the drawn size and never above the cap`() {
        assertThat(localArtworkTargetPx(widthPx = 144, heightPx = 144, capPx = 1080)).isEqualTo(144)
        assertThat(localArtworkTargetPx(widthPx = 3000, heightPx = 200, capPx = 1080)).isEqualTo(1080)
        assertThat(localArtworkTargetPx(widthPx = 0, heightPx = 0, capPx = 1080)).isEqualTo(1)
    }

    @Test
    fun `an album looks in its first few songs with a uri, in album order`() {
        val songs =
            (1..6).map { n -> song(n.toLong(), artworkUri = if (n == 2) " " else "content://media/external/audio/media/$n") }

        val artwork = LocalArtwork.ofAlbum("blue", songs)

        assertThat(artwork?.key).isEqualTo("album:blue")
        assertThat(artwork?.uris)
            .containsExactly(
                "content://media/external/audio/media/1",
                "content://media/external/audio/media/3",
                "content://media/external/audio/media/4",
                "content://media/external/audio/media/5",
            ).inOrder()
        assertThat(LocalArtwork.ofAlbum("none", listOf(song(9, artworkUri = null)))).isNull()
    }

    private fun song(
        id: Long,
        artworkUri: String?,
    ) = LocalSong(
        LocalMediaItem(
            id = id,
            isVideo = false,
            contentUri = "content://media/external/audio/media/$id",
            title = "Song $id",
            durationMs = 1_000L,
            sizeBytes = 1L,
            dateAddedMs = 0L,
            artworkUri = artworkUri,
        ),
    )
}
