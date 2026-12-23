package io.github.aedev.flow.data.video.downloader.tags

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * What an MP4's `moov/udta/meta/ilst` holds, read straight from the boxes with no Media3 and no
 * timeout, so a tag write can tell a file that has no tags from a file whose tags could not be read
 * (ULTRA-033). Only the `moov` box is read, never the media data.
 */
internal sealed interface Mp4IlstSnapshot {
    /** The box walk failed, there is no `moov`, or the `moov` is too large to hold in memory. */
    data object Unreadable : Mp4IlstSnapshot

    /** A readable `moov` with no `ilst`, or an empty one: a file with nothing to keep. */
    data object NoTags : Mp4IlstSnapshot

    /**
     * The `ilst` children's [types] in file order, the exact bytes of the first picture's `data`
     * payload (after its 8-byte type and locale prefix), and the UTF-8 `desc`, which Media3 skips.
     */
    class Tags(
        val types: List<String>,
        val cover: ByteArray?,
        val description: String?,
    ) : Mp4IlstSnapshot {
        /** True when Media3 should have returned entries: anything beyond `desc` and `ldes`. */
        val hasMedia3Atoms: Boolean get() = types.any { it !in MEDIA3_SKIPPED }
    }

    companion object {
        /** Media3 1.11 has no branch for these in `MetadataUtil.parseIlstElement`. */
        private val MEDIA3_SKIPPED = setOf(Mp4TextAtoms.DESCRIPTION, Mp4TextAtoms.LONG_DESCRIPTION)

        fun read(file: File): Mp4IlstSnapshot =
            try {
                FileChannel.open(file.toPath(), StandardOpenOption.READ).use(::read)
            } catch (e: IOException) {
                Unreadable
            }

        fun read(channel: FileChannel): Mp4IlstSnapshot =
            try {
                readOrThrow(channel)
            } catch (e: IOException) {
                Unreadable
            } catch (e: IndexOutOfBoundsException) {
                // A child box whose size runs past its parent inside the in-memory moov.
                Unreadable
            }

        private fun readOrThrow(channel: FileChannel): Mp4IlstSnapshot {
            val moovSpan = Mp4Boxes.topLevel(channel).firstOrNull { it.type == MOOV } ?: return Unreadable
            if (moovSpan.size > MAX_MOOV_BYTES) return Unreadable
            val moov = Mp4Boxes.readFully(channel, moovSpan.start, moovSpan.size.toInt())
            val udta = moov.child(Mp4Boxes.headerSize(moov), UDTA) ?: return NoTags
            val types = mutableListOf<String>()
            var cover: ByteArray? = null
            var description: String? = null
            Mp4Boxes
                .children(udta, Mp4Boxes.headerSize(udta), udta.size)
                .filter { it.type == META }
                .forEach { metaSpan ->
                    val meta = Mp4Boxes.slice(udta, metaSpan)
                    val ilst = meta.child(Mp4Boxes.metaChildrenStart(meta), ILST) ?: return@forEach
                    Mp4Boxes.children(ilst, Mp4Boxes.headerSize(ilst), ilst.size).forEach { entrySpan ->
                        types += entrySpan.type
                        val entry = Mp4Boxes.slice(ilst, entrySpan)
                        when (entrySpan.type) {
                            COVR -> if (cover == null) cover = dataPayload(entry)
                            Mp4TextAtoms.DESCRIPTION -> if (description == null) description = textOf(entry)
                        }
                    }
                }
            return if (types.isEmpty()) NoTags else Tags(types, cover, description)
        }

        private fun dataPayload(entry: ByteArray): ByteArray? {
            val data = entry.child(Mp4Boxes.headerSize(entry), DATA) ?: return null
            val payloadStart = Mp4Boxes.headerSize(data) + DATA_PREFIX_BYTES
            if (data.size < payloadStart) return null
            return data.copyOfRange(payloadStart, data.size)
        }

        private fun textOf(entry: ByteArray): String? {
            val data = entry.child(Mp4Boxes.headerSize(entry), DATA) ?: return null
            val header = Mp4Boxes.headerSize(data)
            if (data.size <= header + DATA_PREFIX_BYTES || data[header + DATA_TYPE_BYTE].toInt() != DATA_TYPE_UTF8) return null
            return String(data, header + DATA_PREFIX_BYTES, data.size - header - DATA_PREFIX_BYTES, Charsets.UTF_8)
                .trim()
                .ifBlank { null }
        }

        private fun ByteArray.child(
            from: Int,
            type: String,
        ): ByteArray? = Mp4Boxes.children(this, from, size).firstOrNull { it.type == type }?.let { Mp4Boxes.slice(this, it) }

        private const val MOOV = "moov"
        private const val UDTA = "udta"
        private const val META = "meta"
        private const val ILST = "ilst"
        private const val DATA = "data"
        private const val COVR = "covr"
        private const val DATA_PREFIX_BYTES = 8
        private const val DATA_TYPE_BYTE = 3
        private const val DATA_TYPE_UTF8 = 1
        private const val MAX_MOOV_BYTES = 64L * 1024 * 1024
    }
}
