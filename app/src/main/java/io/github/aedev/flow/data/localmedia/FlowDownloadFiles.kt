package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.music.DownloadedTrack

/**
 * Fork: the device files that are Flow's own finished downloads, joined to their download rows by
 * file name and size, or by name alone where a row kept no size. Such a file is the YouTube song it
 * was downloaded from, so the music tab, the radio, the stations and the artist and album pages use
 * that song, with its like and its download, and one song never shows up twice: once as a download
 * and again as one of the viewer's files.
 */
class FlowDownloadFiles(
    downloads: List<DownloadedTrack>,
) {
    private val byFile: Map<String, DownloadedTrack> =
        downloads.mapNotNull { row -> row.fileKey()?.let { it to row } }.toMap()

    private val byName: Map<String, DownloadedTrack> =
        downloads
            .filter { it.fileSize <= 0 }
            .mapNotNull { row ->
                row
                    .fileKey()
                    ?.substringBeforeLast(':')
                    ?.takeIf(String::isNotBlank)
                    ?.let { it to row }
            }.toMap()

    /** The finished download [file] is, or null when it is a file of the viewer's own. */
    fun downloadOf(file: LocalMediaItem): DownloadedTrack? = byFile[file.fileKey()] ?: byName[file.fileName.lowercase()]

    /** The YouTube song [file] was downloaded from, or null for a file of the viewer's own. */
    fun songOf(file: LocalMediaItem): String? = downloadOf(file)?.track?.videoId

    /** [files] without Flow's own downloads. */
    fun viewersOwn(files: List<LocalMediaItem>): List<LocalMediaItem> =
        if (byFile.isEmpty() && byName.isEmpty()) files else files.filter { downloadOf(it) == null }
}

/** A device file's name and size, the key it is joined to its download row by. */
internal fun LocalMediaItem.fileKey(): String = "${fileName.lowercase()}:$sizeBytes"

/** A download row's file name and size, or null when its path names no file. */
internal fun DownloadedTrack.fileKey(): String? {
    val raw = filePath.substringAfterLast('/')
    val decoded = runCatching { java.net.URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
    val name = decoded.substringAfterLast('/')
    return name.takeIf(String::isNotBlank)?.lowercase()?.let { "$it:$fileSize" }
}
