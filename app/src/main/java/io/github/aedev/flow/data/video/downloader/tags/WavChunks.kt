package io.github.aedev.flow.data.video.downloader.tags

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.Id3Decoder
import androidx.media3.extractor.metadata.id3.Id3Frame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Reads the tags a WAV file keeps in its own chunks: an ID3v2 tag in an `id3 ` chunk, which Mp3tag,
 * Kid3 and foobar2000 write, and the RIFF `LIST`/`INFO` chunk. Hand-rolled because Media3 1.11's
 * `WavExtractor` reads only the format and the audio and the platform reader keeps neither, so
 * MediaStore titles a tagged WAV by its file name and gives it no artist.
 */
@OptIn(UnstableApi::class)
internal object WavChunks {
    /**
     * The file's tags as Media3 entries, or null when [channel] holds no WAV file. The ID3 tag's
     * frames come first and win; an `INFO` field fills in only what the ID3 tag left out, as the
     * same ID3 frame. [withPictures] off skips decoding the cover, for a read of the text alone.
     */
    fun entries(
        channel: FileChannel,
        withPictures: Boolean = true,
    ): List<Metadata.Entry>? {
        val chunks = read(channel) ?: return null
        val decoder = if (withPictures) Id3Decoder() else Id3Decoder(::notAPicture)
        val tag = chunks.id3?.let { runCatching { decoder.decode(it, it.size) }.getOrNull() }
        val frames = tag?.let { metadata -> List(metadata.length()) { metadata[it] } }.orEmpty()
        val present = frames.mapNotNullTo(HashSet()) { (it as? Id3Frame)?.id }
        val filled =
            InfoFrames.mapNotNull { (field, frame) ->
                chunks.info[field]?.takeUnless { frame in present }?.let { TextInformationFrame(frame, null, listOf(it)) }
            }
        return frames + filled.distinctBy { it.id }
    }

    /** The chunks that carry tags, or null when [channel] holds no RIFF, RF64 or BW64 `WAVE` file. */
    internal fun read(channel: FileChannel): Chunks? {
        val fileSize = channel.size()
        val header = bytes(channel, 0, FILE_HEADER_BYTES) ?: return null
        val form = ascii(header, 0)
        if (form !in Forms || ascii(header, FORM_TYPE_OFFSET) != WAVE) return null
        val info = linkedMapOf<String, String>()
        var id3: ByteArray? = null
        var dataSize64: Long? = null
        var position = FILE_HEADER_BYTES.toLong()
        var seen = 0
        // Taggers often append their chunks after the audio, so the walk seeks past `data`.
        while (position + CHUNK_HEADER_BYTES <= fileSize && seen++ < MAX_CHUNKS) {
            val head = bytes(channel, position, CHUNK_HEADER_BYTES) ?: break
            val id = ascii(head, 0)
            if (!id.all { it in ' '..'~' }) break
            var size = uint32(head, SIZE_OFFSET)
            if (id == DATA && size == RF64_PLACEHOLDER) size = dataSize64 ?: break
            val body = position + CHUNK_HEADER_BYTES
            when {
                id == DS64 && size >= DS64_DATA_SIZE_OFFSET + Long.SIZE_BYTES -> {
                    dataSize64 = bytes(channel, body + DS64_DATA_SIZE_OFFSET, Long.SIZE_BYTES)?.let(::int64)
                }

                id == LIST && size in LIST_TYPE_BYTES..MAX_INFO_BYTES -> {
                    bytes(channel, body, size.toInt())?.takeIf { ascii(it, 0) == INFO }?.let { infoFields(it, info) }
                }

                id.equals(ID3, ignoreCase = true) && id3 == null && size in 1..MAX_ID3_BYTES -> {
                    id3 = bytes(channel, body, size.toInt())
                }
            }
            position = nextChunk(channel, body + size, size, fileSize)
        }
        return Chunks(info, id3)
    }

    internal class Chunks(
        /** `INFO` fields by their four-letter id, the first of each, as text. */
        val info: Map<String, String>,
        /** The raw ID3v2 tag. */
        val id3: ByteArray?,
    )

    /**
     * Chunks start on even offsets, but some writers drop the pad byte after an odd-sized chunk.
     * The unpadded offset is taken only when it holds a chunk id and the padded one does not.
     */
    private fun nextChunk(
        channel: FileChannel,
        end: Long,
        size: Long,
        fileSize: Long,
    ): Long {
        if ((size and 1L) == 0L) return end
        val padded = end + 1
        if (padded + CHUNK_HEADER_BYTES > fileSize || looksLikeChunk(channel, padded)) return padded
        return if (looksLikeChunk(channel, end)) end else padded
    }

    private fun looksLikeChunk(
        channel: FileChannel,
        position: Long,
    ): Boolean = bytes(channel, position, ID_BYTES)?.let { id -> ascii(id, 0).all { it in ' '..'~' } } == true

    private fun infoFields(
        list: ByteArray,
        into: MutableMap<String, String>,
    ) {
        var offset = LIST_TYPE_BYTES
        while (offset + CHUNK_HEADER_BYTES <= list.size) {
            val id = ascii(list, offset)
            val size = uint32(list, offset + SIZE_OFFSET)
            val start = offset + CHUNK_HEADER_BYTES
            if (size > list.size - start) break
            infoText(list, start, size.toInt())?.let { into.putIfAbsent(id, it) }
            offset = start + size.toInt() + (size and 1L).toInt()
        }
    }

    /** INFO text has no declared charset: UTF-8 when it reads as UTF-8, else Windows-1252. */
    private fun infoText(
        bytes: ByteArray,
        start: Int,
        size: Int,
    ): String? {
        var end = start + size
        while (end > start && bytes[end - 1] == 0.toByte()) end--
        val raw = bytes.copyOfRange(start, end)
        val text =
            try {
                Charsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw))
                    .toString()
            } catch (_: CharacterCodingException) {
                String(raw, Windows1252)
            }
        return text.substringBefore('\u0000').trim().ifEmpty { null }
    }

    private fun notAPicture(
        majorVersion: Int,
        id0: Int,
        id1: Int,
        id2: Int,
        id3: Int,
    ): Boolean {
        val apic = id0 == 'A'.code && id1 == 'P'.code && id2 == 'I'.code && id3 == 'C'.code
        val pic = majorVersion == 2 && id0 == 'P'.code && id1 == 'I'.code && id2 == 'C'.code
        return !apic && !pic
    }

    private fun bytes(
        channel: FileChannel,
        position: Long,
        count: Int,
    ): ByteArray? {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, position + buffer.position()) < 0) return null
        }
        return buffer.array()
    }

    private fun ascii(
        bytes: ByteArray,
        offset: Int,
    ): String = String(bytes, offset, ID_BYTES, Charsets.ISO_8859_1)

    private fun uint32(
        bytes: ByteArray,
        offset: Int,
    ): Long =
        ByteBuffer
            .wrap(bytes, offset, Int.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .int
            .toLong() and UINT32_MASK

    private fun int64(bytes: ByteArray): Long = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).long

    /** The `INFO` fields taggers write, as the ID3 frames [EmbeddedTags] reads them from; `ITRK` before `IPRT`. */
    private val InfoFrames =
        mapOf(
            "INAM" to "TIT2",
            "IART" to "TPE1",
            "IPRD" to "TALB",
            "IGNR" to "TCON",
            "ICRD" to "TDRC",
            "ITRK" to "TRCK",
            "IPRT" to "TRCK",
        )
    private val Forms = setOf("RIFF", "RF64", "BW64")
    private val Windows1252: Charset = Charset.forName("windows-1252")
    private const val WAVE = "WAVE"
    private const val DATA = "data"
    private const val DS64 = "ds64"
    private const val LIST = "LIST"
    private const val INFO = "INFO"
    private const val ID3 = "id3 "
    private const val ID_BYTES = 4
    private const val SIZE_OFFSET = 4
    private const val FORM_TYPE_OFFSET = 8
    private const val FILE_HEADER_BYTES = 12
    private const val CHUNK_HEADER_BYTES = 8
    private const val LIST_TYPE_BYTES = 4
    private const val DS64_DATA_SIZE_OFFSET = 8L
    private const val RF64_PLACEHOLDER = 0xFFFFFFFFL
    private const val UINT32_MASK = 0xFFFFFFFFL
    private const val MAX_CHUNKS = 256
    private const val MAX_INFO_BYTES = 64L * 1024
    private const val MAX_ID3_BYTES = 16L * 1024 * 1024
}

/** The tags of the WAV file [uri] points at, or null when it is no WAV file or cannot be opened. */
internal fun Context.wavEntries(
    uri: Uri,
    withPictures: Boolean = true,
): List<Metadata.Entry>? =
    runCatching {
        contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { WavChunks.entries(it, withPictures) }
        }
    }.getOrNull()

/** Whether a file is a WAV file by its MIME type or name, for choices made before it is opened. */
internal fun isWavFile(
    mimeType: String?,
    fileName: String?,
): Boolean =
    mimeType?.lowercase() in WavMimeTypes ||
        fileName?.substringAfterLast('.', "")?.lowercase() in WavExtensions

private val WavMimeTypes = setOf("audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave")
private val WavExtensions = setOf("wav", "wave")
