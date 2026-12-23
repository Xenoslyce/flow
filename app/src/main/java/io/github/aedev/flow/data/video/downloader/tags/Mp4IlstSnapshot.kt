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
     * [kept] holds, whole and in file order, every child a tag write must carry over as it is: the
     * picture (any size or format, every image in it) and each atom [IlstAtoms] does not rebuild, such
     * as a composer, sort names, ReplayGain or another app's `----` freeform values.
     */
    class Tags(
        val types: List<String>,
        val cover: ByteArray?,
        val description: String?,
        val kept: List<ByteArray> = emptyList(),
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
            val kept = mutableListOf<ByteArray>()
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
                        if (carriedOver(entrySpan.type, entry)) kept += entry
                        when (entrySpan.type) {
                            COVR -> if (cover == null) cover = dataPayload(entry)
                            Mp4TextAtoms.DESCRIPTION -> if (description == null) description = textOf(entry)
                        }
                    }
                }
            return if (types.isEmpty()) NoTags else Tags(types, cover, description, kept)
        }

        /** Whether a tag write keeps [entry] byte for byte: anything but the atoms it writes itself. */
        private fun carriedOver(
            type: String,
            entry: ByteArray,
        ): Boolean =
            when (type) {
                in REBUILT -> false
                FREEFORM -> freeformMean(entry) != FlowTagFields.NAMESPACE
                else -> true
            }

        /** The `mean` of a `----` atom: whose freeform value it is. */
        private fun freeformMean(entry: ByteArray): String? {
            val mean = entry.child(Mp4Boxes.headerSize(entry), MEAN) ?: return null
            val start = Mp4Boxes.headerSize(mean) + FULL_BOX_PREFIX_BYTES
            if (mean.size < start) return null
            return String(mean, start, mean.size - start, Charsets.UTF_8)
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
        private const val FREEFORM = "----"
        private const val MEAN = "mean"
        private const val FULL_BOX_PREFIX_BYTES = 4

        /**
         * The atoms [IlstAtoms.build] writes from the tags, so a write never doubles them (`gnre`, the
         * old numeric genre, comes back as the `©gen` Media3 read it as).
         */
        private val REBUILT =
            setOf(
                "\u00A9nam",
                "\u00A9ART",
                "\u00A9alb",
                "aART",
                "trkn",
                "disk",
                "\u00A9gen",
                "gnre",
                "\u00A9day",
                "\u00A9cmt",
                Mp4TextAtoms.DESCRIPTION,
                "\u00A9lyr",
                "\u00A9too",
            )
        private const val DATA_PREFIX_BYTES = 8
        private const val DATA_TYPE_BYTE = 3
        private const val DATA_TYPE_UTF8 = 1
        private const val MAX_MOOV_BYTES = 64L * 1024 * 1024
    }
}
