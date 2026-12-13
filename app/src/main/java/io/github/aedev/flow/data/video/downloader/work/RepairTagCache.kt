package io.github.aedev.flow.data.video.downloader.work

import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import java.io.File

/**
 * Each file's tags read once per repair check, a file with none included, so every count shares one
 * read. The check reads every media file in the download folders and keeps the answers until it
 * ends; an embedded cover can be a megabyte, so a few hundred downloads would hold hundreds of
 * megabytes. Only the text is kept: no count or plan looks at the picture, and a write reads the
 * file again before it changes anything.
 */
internal class RepairTagCache(
    private val readTags: suspend (File) -> EmbeddedTags?,
) {
    private val read = HashMap<String, EmbeddedTags?>()

    suspend fun of(file: File): EmbeddedTags? {
        val key = file.absolutePath
        if (read.containsKey(key)) return read[key]
        return readTags(file)?.withoutCover().also { read[key] = it }
    }
}

/**
 * These tags without the picture's bytes. A file whose only tag was its picture still reads as
 * tagged, so the check does not take it for an untagged file that may not open.
 */
internal fun EmbeddedTags.withoutCover(): EmbeddedTags =
    if (cover == null) {
        this
    } else {
        EmbeddedTags(
            flow = flow,
            title = title,
            artist = artist,
            album = album,
            cover = null,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            trackTotal = trackTotal,
            discNumber = discNumber,
            genre = genre,
            releaseDate = releaseDate,
            description = description,
            comment = comment,
            lyrics = lyrics,
        )
    }
