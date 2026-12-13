package io.github.aedev.flow.data.video.downloader.work

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import io.github.aedev.flow.data.video.downloader.tags.DownloadTags
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.data.video.downloader.tags.planDownloadTagRepair
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.File

/**
 * The repair check reads every download's tags and keeps them until it ends. Keeping each file's
 * cover picture as well filled the heap on a phone with a few hundred downloads (ULTRA-032), so the
 * cache keeps only the text, and nothing the check counts or plans may change because of that.
 */
class RepairTagCacheTest {
    private val cover = ByteArray(COVER_BYTES) { 7 }

    private fun fullTags(picture: ByteArray? = cover) =
        EmbeddedTags(
            flow = DownloadTags(kind = DownloadKind.MUSIC, videoId = "v1", title = "Song", artists = listOf("Artist")),
            title = "Song",
            artist = "Artist",
            album = "Album",
            cover = picture,
            albumArtist = "Album Artist",
            trackNumber = 3,
            trackTotal = 12,
            discNumber = 1,
            genre = "Pop",
            releaseDate = "2024",
            description = "About the song",
            comment = "https://www.youtube.com/watch?v=v1",
            lyrics = "La la la",
        )

    @Test
    fun `cached tags keep every text field and drop the picture`() =
        runTest {
            val read = fullTags()
            val cache = RepairTagCache { read }

            val kept = cache.of(File("/music/song.m4a"))!!

            assertThat(kept.cover).isNull()
            assertThat(kept.flow).isSameInstanceAs(read.flow)
            assertThat(kept.title).isEqualTo("Song")
            assertThat(kept.artist).isEqualTo("Artist")
            assertThat(kept.album).isEqualTo("Album")
            assertThat(kept.albumArtist).isEqualTo("Album Artist")
            assertThat(kept.trackNumber).isEqualTo(3)
            assertThat(kept.trackTotal).isEqualTo(12)
            assertThat(kept.discNumber).isEqualTo(1)
            assertThat(kept.genre).isEqualTo("Pop")
            assertThat(kept.releaseDate).isEqualTo("2024")
            assertThat(kept.description).isEqualTo("About the song")
            assertThat(kept.comment).isEqualTo("https://www.youtube.com/watch?v=v1")
            assertThat(kept.lyrics).isEqualTo("La la la")
        }

    @Test
    fun `each file is read once however often a count asks`() =
        runTest {
            var reads = 0
            val cache =
                RepairTagCache {
                    reads++
                    fullTags()
                }
            val file = File("/music/song.m4a")

            val first = cache.of(file)
            val second = cache.of(file)

            assertThat(reads).isEqualTo(1)
            assertThat(second).isSameInstanceAs(first)
        }

    @Test
    fun `a file with no tags is remembered as having none`() =
        runTest {
            var reads = 0
            val cache =
                RepairTagCache {
                    reads++
                    null
                }
            val file = File("/music/untagged.opus")

            assertThat(cache.of(file)).isNull()
            assertThat(cache.of(file)).isNull()
            assertThat(reads).isEqualTo(1)
        }

    @Test
    fun `a file whose only tag is its picture still reads as tagged`() =
        runTest {
            val pictureOnly = EmbeddedTags(flow = null, title = null, artist = null, album = null, cover = cover)
            val cache = RepairTagCache { pictureOnly }

            val kept = cache.of(File("/music/art-only.m4a"))

            // The check only asks whether an untagged file opens; a file with a picture is not untagged.
            assertThat(kept).isNotNull()
            assertThat(kept!!.cover).isNull()
        }

    @Test
    fun `tags without a picture are returned as they are`() {
        val noPicture = fullTags(picture = null)

        assertThat(noPicture.withoutCover()).isSameInstanceAs(noPicture)
    }

    @Test
    fun `a whole library of cached tags holds no picture bytes`() =
        runTest {
            val cache = RepairTagCache { file -> fullTags(picture = ByteArray(COVER_BYTES) { file.name.length.toByte() }) }

            val kept = (1..LIBRARY_SIZE).map { cache.of(File("/music/song-$it.m4a")) }

            assertThat(kept.sumOf { it?.cover?.size ?: 0 }).isEqualTo(0)
        }

    @Test
    fun `dropping the picture plans the same repair`() {
        val stored = DownloadTags(kind = DownloadKind.MUSIC, videoId = "v1", title = "Song", artists = listOf("Artist"), genre = "Rock")
        val sparse = EmbeddedTags(flow = null, title = "Song", artist = null, album = null, cover = cover, trackNumber = 4)

        fun plan(embedded: EmbeddedTags) =
            planDownloadTagRepair(
                videoId = "v1",
                filePath = "/music/song.m4a",
                hasDownloadRecord = true,
                stored = stored,
                embedded = embedded,
                fileName = "song.m4a",
            )

        assertThat(plan(sparse.withoutCover())).isEqualTo(plan(sparse))
        assertThat(plan(fullTags().withoutCover())).isEqualTo(plan(fullTags()))
    }

    private companion object {
        const val COVER_BYTES = 256 * 1024
        const val LIBRARY_SIZE = 50
    }
}
