package io.github.aedev.flow.data.video.downloader.tags

import android.app.Application
import androidx.media3.extractor.metadata.id3.Id3Decoder
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs under Robolectric because Media3's ParsableByteArray reads Build.FINGERPRINT when it first
 * loads, and that is null on the plain JVM, so every ID3 decode there fails before it starts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WavChunksTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `INFO fields written after the audio read as the ID3 frames they match`() {
        val file =
            wav(
                fmt(),
                data(AUDIO_BYTES),
                info(
                    "INAM" to text("Slow Tide"),
                    "IART" to text("North Choir"),
                    "IPRD" to text("Harbour Lights"),
                    "IGNR" to text("Ambient"),
                    "ICRD" to text("2018-06-15"),
                    "ITRK" to text("3/18"),
                ),
            )

        val tags = EmbeddedTags.fromEntries(entries(file)!!)

        assertThat(tags.title).isEqualTo("Slow Tide")
        assertThat(tags.artist).isEqualTo("North Choir")
        assertThat(tags.album).isEqualTo("Harbour Lights")
        assertThat(tags.genre).isEqualTo("Ambient")
        assertThat(tags.releaseDate).isEqualTo("2018-06-15")
        assertThat(tags.trackNumber).isEqualTo(3)
        assertThat(tags.trackTotal).isEqualTo(18)
    }

    @Test
    fun `the ID3 chunk is handed over whole, as Media3's decoder reads it`() {
        val tag = id3(textFrame("TIT2", "Slow Tide"))
        val file = wav(fmt(), data(AUDIO_BYTES), chunk("id3 ", tag))

        val chunks = FileInputStream(file).channel.use { WavChunks.read(it) }

        assertThat(chunks!!.id3).isEqualTo(tag)
        val decoded = Id3Decoder().decode(tag, tag.size)
        assertThat(decoded).isNotNull()
        assertThat((decoded!![0] as TextInformationFrame).values).containsExactly("Slow Tide")
    }

    @Test
    fun `the ID3 chunk wins and INFO fills in what it leaves out`() {
        val file =
            wav(
                fmt(),
                data(AUDIO_BYTES),
                info("INAM" to text("01 track - slow tide r4"), "IPRD" to text("Harbour Lights")),
                chunk("id3 ", id3(textFrame("TIT2", "Slow Tide"), textFrame("TPE1", "North Choir"), textFrame("TPE2", "North Choir"))),
            )

        val tags = EmbeddedTags.fromEntries(entries(file)!!)

        assertThat(tags.title).isEqualTo("Slow Tide")
        assertThat(tags.artist).isEqualTo("North Choir")
        assertThat(tags.albumArtist).isEqualTo("North Choir")
        assertThat(tags.album).isEqualTo("Harbour Lights")
    }

    @Test
    fun `the cover in the ID3 chunk is found, and left out of a read of the text`() {
        val picture = ByteArray(PICTURE_BYTES) { (it % 251).toByte() }
        val file = wav(fmt(), data(AUDIO_BYTES), chunk("ID3 ", id3(textFrame("TIT2", "Slow Tide"), pictureFrame(picture))))

        assertThat(entries(file)!!.coverPicture()).isEqualTo(picture)
        val textOnly = entries(file, withPictures = false)!!
        assertThat(textOnly.coverPicture()).isNull()
        assertThat(EmbeddedTags.fromEntries(textOnly).title).isEqualTo("Slow Tide")
    }

    @Test
    fun `an odd sized chunk is followed past its pad byte, or without one when the writer dropped it`() {
        val tagged = info("IART" to text("North Choir"))
        val padded = wav(fmt(), data(ODD_AUDIO_BYTES), tagged)
        val unpadded = wav(fmt(), data(ODD_AUDIO_BYTES, pad = false), tagged)

        assertThat(EmbeddedTags.fromEntries(entries(padded)!!).artist).isEqualTo("North Choir")
        assertThat(EmbeddedTags.fromEntries(entries(unpadded)!!).artist).isEqualTo("North Choir")
    }

    @Test
    fun `an RF64 file's audio size is taken from its ds64 chunk`() {
        val ds64 =
            ByteBuffer
                .allocate(DS64_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putLong(0L)
                .putLong(AUDIO_BYTES.toLong())
                .putLong(0L)
                .putInt(0)
                .array()
        val audio = chunk("data", ByteArray(AUDIO_BYTES)).also { header(it, RF64_PLACEHOLDER) }
        val file = wav(chunk("ds64", ds64), fmt(), audio, info("INAM" to text("Slow Tide")), form = "RF64")

        assertThat(EmbeddedTags.fromEntries(entries(file)!!).title).isEqualTo("Slow Tide")
    }

    @Test
    fun `INFO text that is not UTF-8 is read as Windows-1252`() {
        val file =
            wav(
                fmt(),
                info("IART" to text("Beyoncé", charset = charset("windows-1252")), "INAM" to text("Sigur Rós")),
            )

        val tags = EmbeddedTags.fromEntries(entries(file)!!)

        assertThat(tags.artist).isEqualTo("Beyoncé")
        assertThat(tags.title).isEqualTo("Sigur Rós")
    }

    @Test
    fun `a WAV file without tags has none, and other files are not WAV files`() {
        assertThat(entries(wav(fmt(), data(AUDIO_BYTES)))).isEmpty()
        assertThat(entries(file(ascii("RIFF") + le32(4) + ascii("AVI ")))).isNull()
        assertThat(entries(file(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(AUDIO_BYTES)))).isNull()
        assertThat(entries(file(ascii("RIFF")))).isNull()
    }

    @Test
    fun `WAV files are known by their type or their name`() {
        assertThat(isWavFile("audio/x-wav", null)).isTrue()
        assertThat(isWavFile("", "01 Slow Tide.WAV")).isTrue()
        assertThat(isWavFile(null, "/music/Slow Tide.wave")).isTrue()
        assertThat(isWavFile("audio/mpeg", "Slow Tide.mp3")).isFalse()
    }

    private fun entries(
        file: File,
        withPictures: Boolean = true,
    ) = FileInputStream(file).channel.use { WavChunks.entries(it, withPictures) }

    private fun wav(
        vararg chunks: ByteArray,
        form: String = "RIFF",
    ): File {
        val body = chunks.fold(ascii("WAVE")) { all, chunk -> all + chunk }
        val size = if (form == "RIFF") body.size.toLong() else RF64_PLACEHOLDER
        return file(ascii(form) + le32(size) + body)
    }

    private fun file(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    private fun fmt(): ByteArray =
        chunk(
            "fmt ",
            ByteBuffer
                .allocate(FMT_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(1)
                .putShort(2)
                .putInt(SAMPLE_RATE)
                .putInt(SAMPLE_RATE * 4)
                .putShort(4)
                .putShort(16)
                .array(),
        )

    private fun data(
        size: Int,
        pad: Boolean = true,
    ): ByteArray = chunk("data", ByteArray(size) { 1 }, pad)

    private fun info(vararg fields: Pair<String, ByteArray>): ByteArray =
        chunk("LIST", fields.fold(ascii("INFO")) { all, (id, value) -> all + chunk(id, value) })

    private fun text(
        value: String,
        charset: java.nio.charset.Charset = Charsets.UTF_8,
    ): ByteArray = value.toByteArray(charset) + byteArrayOf(0)

    private fun chunk(
        id: String,
        body: ByteArray,
        pad: Boolean = true,
    ): ByteArray {
        val padding = if (pad && body.size % 2 == 1) byteArrayOf(0) else ByteArray(0)
        return ascii(id) + le32(body.size.toLong()) + body + padding
    }

    /** Overwrites [chunk]'s declared size. */
    private fun header(
        chunk: ByteArray,
        size: Long,
    ) {
        le32(size).copyInto(chunk, destinationOffset = 4)
    }

    /** An ID3v2.4 tag holding [frames]. */
    private fun id3(vararg frames: ByteArray): ByteArray {
        val body = frames.fold(ByteArray(0)) { all, frame -> all + frame }
        return ascii("ID3") + byteArrayOf(4, 0, 0) + syncsafe(body.size) + body
    }

    private fun textFrame(
        id: String,
        value: String,
    ): ByteArray = frame(id, byteArrayOf(UTF_8_ENCODING) + value.toByteArray(Charsets.UTF_8))

    private fun pictureFrame(picture: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(UTF_8_ENCODING.toInt())
        body.write(ascii("image/jpeg") + byteArrayOf(0))
        body.write(FRONT_COVER)
        body.write(0)
        body.write(picture)
        return frame("APIC", body.toByteArray())
    }

    private fun frame(
        id: String,
        body: ByteArray,
    ): ByteArray = ascii(id) + syncsafe(body.size) + byteArrayOf(0, 0) + body

    private fun syncsafe(size: Int): ByteArray =
        byteArrayOf(
            (size shr 21 and SEVEN_BITS).toByte(),
            (size shr 14 and SEVEN_BITS).toByte(),
            (size shr 7 and SEVEN_BITS).toByte(),
            (size and SEVEN_BITS).toByte(),
        )

    private fun le32(value: Long): ByteArray =
        ByteBuffer
            .allocate(Int.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(value.toInt())
            .array()

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    private companion object {
        const val AUDIO_BYTES = 64
        const val ODD_AUDIO_BYTES = 63
        const val PICTURE_BYTES = 300
        const val SAMPLE_RATE = 44_100
        const val FMT_BYTES = 16
        const val DS64_BYTES = 28
        const val RF64_PLACEHOLDER = 0xFFFFFFFFL
        const val UTF_8_ENCODING: Byte = 3
        const val FRONT_COVER = 3
        const val SEVEN_BITS = 0x7F
    }
}
