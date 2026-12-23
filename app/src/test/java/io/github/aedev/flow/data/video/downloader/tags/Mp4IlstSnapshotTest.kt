package io.github.aedev.flow.data.video.downloader.tags

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer

/** ULTRA-033: the box-level read that tells "no tags" from "tags that could not be read". */
class Mp4IlstSnapshotTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(64) { it.toByte() }

    private val tags =
        DownloadTags(
            kind = DownloadKind.MUSIC,
            videoId = "abcdefghijk",
            title = "Song",
            artists = listOf("Artist"),
            description = "Official audio",
        )

    @Test
    fun `a file without moov is unreadable`() {
        val bytes = Mp4Fixtures.ftyp() + Mp4Fixtures.box("mdat", Mp4Fixtures.MDAT_PAYLOAD)
        assertThat(read(bytes)).isEqualTo(Mp4IlstSnapshot.Unreadable)
    }

    @Test
    fun `a truncated file is unreadable`() {
        val bytes = Mp4Fixtures.moovLast().bytes.let { it.copyOf(it.size - 10) }
        assertThat(read(bytes)).isEqualTo(Mp4IlstSnapshot.Unreadable)
    }

    @Test
    fun `a bare file has no tags`() {
        assertThat(read(Mp4Fixtures.moovLast().bytes)).isEqualTo(Mp4IlstSnapshot.NoTags)
        assertThat(read(Mp4Fixtures.moovFirst().bytes)).isEqualTo(Mp4IlstSnapshot.NoTags)
    }

    @Test
    fun `an empty ilst has no tags`() {
        val udta = unmarkedUdta()
        assertThat(read(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)).isEqualTo(Mp4IlstSnapshot.NoTags)
    }

    @Test
    fun `flow's own write reads back with the exact picture bytes and the description`() {
        val file = folder.newFile("song.m4a").apply { writeBytes(Mp4Fixtures.moovLast().bytes) }
        Mp4TagWriter().write(file, tags, jpeg)

        val snapshot = Mp4IlstSnapshot.read(file) as Mp4IlstSnapshot.Tags

        assertThat(snapshot.cover).isEqualTo(jpeg)
        assertThat(snapshot.description).isEqualTo("Official audio")
        assertThat(snapshot.types).containsAtLeast("\u00A9nam", "\u00A9ART", "desc", "covr").inOrder()
        assertThat(snapshot.hasMedia3Atoms).isTrue()
    }

    @Test
    fun `a description alone is nothing media3 would return`() {
        val udta = unmarkedUdta(entry("desc", text("Only a description")))
        val snapshot = read(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes) as Mp4IlstSnapshot.Tags

        assertThat(snapshot.hasMedia3Atoms).isFalse()
        assertThat(snapshot.cover).isNull()
        assertThat(snapshot.description).isEqualTo("Only a description")
    }

    @Test
    fun `a picture another tagger wrote is read as stored, whatever its format`() {
        val bmp = byteArrayOf(0x42, 0x4D) + ByteArray(32)
        val udta = unmarkedUdta(entry("\u00A9nam", text("Title")), entry("covr", data(type = 27, bmp)))
        val snapshot = read(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes) as Mp4IlstSnapshot.Tags

        assertThat(snapshot.cover).isEqualTo(bmp)
        assertThat(snapshot.types).containsExactly("\u00A9nam", "covr").inOrder()
    }

    private fun read(bytes: ByteArray): Mp4IlstSnapshot = Mp4IlstSnapshot.read(folder.newFile().apply { writeBytes(bytes) })

    companion object {
        /** `udta/meta/ilst` laid out the way Mp4TagWriter does, with no Flow marker. */
        fun unmarkedUdta(vararg entries: ByteArray): ByteArray {
            val hdlr = Mp4Fixtures.box("hdlr", ByteArray(8), "mdirappl".toByteArray(Charsets.ISO_8859_1), ByteArray(9))
            return Mp4Fixtures.box("udta", Mp4Fixtures.box("meta", ByteArray(4), hdlr, Mp4Fixtures.box("ilst", *entries)))
        }

        fun entry(
            type: String,
            data: ByteArray,
        ): ByteArray = Mp4Fixtures.box(type, data)

        fun text(value: String): ByteArray = data(type = 1, value.toByteArray(Charsets.UTF_8))

        fun data(
            type: Int,
            value: ByteArray,
        ): ByteArray =
            Mp4Fixtures.box(
                "data",
                ByteBuffer
                    .allocate(8)
                    .putInt(type)
                    .putInt(0)
                    .array(),
                value,
            )
    }
}
