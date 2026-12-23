package io.github.aedev.flow.data.video.downloader.work

import androidx.media3.common.Metadata
import androidx.media3.common.util.Log
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.container.Mp4Box
import androidx.media3.extractor.mp4.BoxParser
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.DownloadTags
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.data.video.downloader.tags.Mp4Fixtures
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshot
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.data
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.entry
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.text
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.unmarkedUdta
import io.github.aedev.flow.data.video.downloader.tags.Mp4TagWriter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ULTRA-033: a repair write keeps the picture and every value the file had, refuses a file whose
 * tags it could not read, and leaves a field the file gained since planning alone.
 */
class PreservingTagWriteTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val writer = Mp4TagWriter()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(256) { it.toByte() }

    private val record =
        DownloadTags(
            kind = DownloadKind.MUSIC,
            videoId = "abcdefghijk",
            title = "Record title",
            artists = listOf("Record Artist"),
        )

    @Before
    fun configureMedia3ForJvm() {
        ParsableByteArray.setShouldEnforceLimitOnLegacyMethods(true)
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
    }

    @After
    fun restoreMedia3Defaults() {
        ParsableByteArray.setShouldEnforceLimitOnLegacyMethods(null)
        Log.setLogLevel(Log.LOG_LEVEL_ALL)
    }

    private val preserving = PreservingTagWrite(writer) { file -> entriesOf(file) }

    @Test
    fun `a bare file gets the album and stays without a picture`() =
        runTest {
            val file = m4a(Mp4Fixtures.moovLast().bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            plan as PreservingTagWrite.Plan.Write
            assertThat(plan.cover).isNull()
            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan)).isNull()
            assertThat(read(copy).album).isEqualTo("Album")
            assertThat((Mp4IlstSnapshot.read(copy) as Mp4IlstSnapshot.Tags).cover).isNull()
        }

    @Test
    fun `an unmarked file keeps its own title, artist and picture`() =
        runTest {
            val udta =
                unmarkedUdta(entry("\u00A9nam", text("File title")), entry("\u00A9ART", text("File Artist")), entry("covr", data(13, jpeg)))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            plan as PreservingTagWrite.Plan.Write
            assertThat(plan.tags.title).isEqualTo("File title")
            assertThat(plan.tags.artists).containsExactly("File Artist")
            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan)).isNull()
            val after = read(copy)
            assertThat(after.title).isEqualTo("File title")
            assertThat(after.artist).isEqualTo("File Artist")
            assertThat(after.album).isEqualTo("Album")
            assertThat((Mp4IlstSnapshot.read(copy) as Mp4IlstSnapshot.Tags).cover).isEqualTo(jpeg)
        }

    @Test
    fun `flow's own file keeps its picture after a write`() =
        runTest {
            val file = m4a(Mp4Fixtures.moovLast().bytes)
            writer.write(file, record.copy(title = "Flow title"), jpeg)

            val plan = preserving.plan(file, mapOf(DownloadTagField.GENRE to "Pop"), record, overridePopulated = false)

            plan as PreservingTagWrite.Plan.Write
            assertThat(plan.tags.title).isEqualTo("Flow title")
            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan)).isNull()
            assertThat(read(copy).genre).isEqualTo("Pop")
            assertThat((Mp4IlstSnapshot.read(copy) as Mp4IlstSnapshot.Tags).cover).isEqualTo(jpeg)
        }

    @Test
    fun `an oversized picture is carried over as it is`() =
        runTest {
            val big = jpeg + ByteArray(1_000_001)
            val udta = unmarkedUdta(entry("\u00A9nam", text("File title")), entry("covr", data(13, big)))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan as PreservingTagWrite.Plan.Write)).isNull()
            assertThat((Mp4IlstSnapshot.read(copy) as Mp4IlstSnapshot.Tags).cover).isEqualTo(big)
        }

    @Test
    fun `a picture in a format flow cannot embed is carried over as it is`() =
        runTest {
            val bmp = byteArrayOf(0x42, 0x4D) + ByteArray(64)
            val udta = unmarkedUdta(entry("\u00A9nam", text("File title")), entry("covr", data(27, bmp)))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan as PreservingTagWrite.Plan.Write)).isNull()
            assertThat((Mp4IlstSnapshot.read(copy) as Mp4IlstSnapshot.Tags).cover).isEqualTo(bmp)
        }

    @Test
    fun `a file whose boxes are damaged is refused`() =
        runTest {
            val file = m4a(Mp4Fixtures.moovLast().bytes.let { it.copyOf(it.size - 10) })

            val plan = preserving.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            assertThat(plan).isInstanceOf(PreservingTagWrite.Plan.Refused::class.java)
        }

    @Test
    fun `tags that media3 returned nothing for are refused`() =
        runTest {
            val udta = unmarkedUdta(entry("\u00A9nam", text("File title")))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)
            val timedOut = PreservingTagWrite(writer) { emptyList() }

            val plan = timedOut.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            assertThat(plan).isInstanceOf(PreservingTagWrite.Plan.Refused::class.java)
        }

    @Test
    fun `a description alone is not a failed read`() =
        runTest {
            val udta = unmarkedUdta(entry("desc", text("Only a description")))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)
            val emptyRead = PreservingTagWrite(writer) { emptyList() }

            val plan = emptyRead.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            plan as PreservingTagWrite.Plan.Write
            assertThat(plan.tags.description).isEqualTo("Only a description")
        }

    @Test
    fun `a field filled since planning is kept by the automatic pass`() =
        runTest {
            val udta = unmarkedUdta(entry("\u00A9nam", text("File title")), entry("\u00A9ART", text("Y")))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ARTIST to "X"), record, overridePopulated = false)

            assertThat(plan).isEqualTo(PreservingTagWrite.Plan.NothingToDo)
        }

    @Test
    fun `write tags to file writes what the viewer picked over a filled field`() =
        runTest {
            val udta = unmarkedUdta(entry("\u00A9nam", text("File title")), entry("\u00A9ART", text("Y")))
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ARTIST to "X"), record, overridePopulated = true)

            plan as PreservingTagWrite.Plan.Write
            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan)).isNull()
            assertThat(read(copy).artist).isEqualTo("X")
            assertThat(read(copy).title).isEqualTo("File title")
        }

    @Test
    fun `recheck keeps missing and blank fields and drops filled ones`() {
        val current = EmbeddedTags(flow = null, title = "T", artist = " ", album = "Same", cover = null)
        val planned =
            mapOf(
                DownloadTagField.TITLE to "Other",
                DownloadTagField.ARTIST to "A",
                DownloadTagField.ALBUM to "Same",
                DownloadTagField.GENRE to "Pop",
            )

        assertThat(recheckPlannedFields(planned, current).keys).containsExactly(DownloadTagField.ARTIST, DownloadTagField.GENRE)
        assertThat(recheckPlannedFields(planned, null)).isEqualTo(planned)
    }

    @Test
    fun `a kept field that changed is caught, a written one is not`() {
        val before = EmbeddedTags(flow = null, title = "T", artist = "A", album = null, cover = null, lyrics = "la la")
        val sameButAlbum = EmbeddedTags(flow = null, title = "T", artist = "A", album = "New", cover = null, lyrics = "la la")
        val lostArtist = EmbeddedTags(flow = null, title = "T", artist = "Record Artist", album = "New", cover = null, lyrics = "la la")
        val lostLyrics = EmbeddedTags(flow = null, title = "T", artist = "A", album = "New", cover = null)

        assertThat(preservedFieldsMatch(before, sameButAlbum, setOf(DownloadTagField.ALBUM))).isTrue()
        assertThat(preservedFieldsMatch(before, lostArtist, setOf(DownloadTagField.ALBUM))).isFalse()
        assertThat(preservedFieldsMatch(before, lostArtist, setOf(DownloadTagField.ALBUM, DownloadTagField.ARTIST))).isTrue()
        assertThat(preservedFieldsMatch(before, lostLyrics, setOf(DownloadTagField.ALBUM))).isFalse()
    }

    @Test
    fun `pictures match only byte for byte`() {
        assertThat(sameCover(null, null)).isTrue()
        assertThat(sameCover(jpeg, jpeg.copyOf())).isTrue()
        assertThat(sameCover(jpeg, null)).isFalse()
        assertThat(sameCover(null, jpeg)).isFalse()
        assertThat(sameCover(jpeg, jpeg.copyOf(jpeg.size - 1))).isFalse()
    }

    @Test
    fun `the record fills only what an unmarked file lacks`() {
        val file = EmbeddedTags(flow = null, title = "File title", artist = null, album = "File album", cover = null, comment = "note")

        val base = preservingBase(file, record.copy(album = "Record album", sourceUrl = "https://example.invalid/"))

        assertThat(base.title).isEqualTo("File title")
        assertThat(base.artists).containsExactly("Record Artist")
        assertThat(base.album).isEqualTo("File album")
        assertThat(base.sourceUrl).isEqualTo("note")
    }

    private fun m4a(bytes: ByteArray): File = folder.newFile("song-${System.nanoTime()}.m4a").apply { writeBytes(bytes) }

    private fun copyOf(file: File): File = File(folder.root, ".${file.name}.flowrepair").also { file.copyTo(it, overwrite = true) }

    private fun read(file: File): EmbeddedTags = EmbeddedTags.fromEntries(entriesOf(file))

    private fun entriesOf(file: File): List<Metadata.Entry> {
        val bytes = file.readBytes()
        val udta = Mp4Fixtures.find(bytes, "moov", "udta") ?: return emptyList()
        val metadata =
            BoxParser.parseUdta(
                Mp4Box.LeafBox(Mp4Box.TYPE_udta, ParsableByteArray(udta.bytes.copyOfRange(udta.start, udta.end))),
                false,
            )
        return List(metadata.length()) { metadata[it] }
    }
}
