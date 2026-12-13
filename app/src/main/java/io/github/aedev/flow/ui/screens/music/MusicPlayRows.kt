package io.github.aedev.flow.ui.screens.music

import android.net.Uri
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack

/*
 * Fork (ULTRA-019): what a tapped play hands the player. The list as it was shown is the queue,
 * whichever row started it, and each row plays from its own copy: a file on this device from its
 * media address, a download from its file, a feed episode from its own address; any other song
 * streams. A start position the caller gives, zero included, is where the song starts.
 */

/**
 * Where each of [rows] plays from, by its own id. A download wins over a feed episode's address,
 * as before; a device file's id names nothing else, so its address cannot clash with either.
 */
internal fun rowUris(
    rows: List<MusicTrack>,
    deviceUri: (String) -> Uri?,
    direct: Map<String, Uri>,
    downloaded: Map<String, Uri>,
): Map<String, Uri> {
    val device = rows.mapNotNull { row -> deviceUri(row.videoId)?.let { row.videoId to it } }.toMap()
    return direct + downloaded + device
}

/**
 * [rowUris] read from the device: the media index for device files, the download records for the
 * rest. A device file is never looked up as a download, so a list of device files costs no reads.
 */
internal suspend fun MusicPlayStart.rowUris(rows: List<MusicTrack>): Map<String, Uri> {
    val distinct = rows.distinctBy { it.videoId }
    val online = distinct.filterNot { LocalMediaIds.isLocal(it.videoId) }
    return rowUris(distinct, LocalMediaIds::audioUri, MusicPlayStart.directAudioUris(online), downloadedUris(online))
}

/** The queue a play starts with: the list as shown, or the song alone when there is no list. */
internal fun startQueue(
    lead: MusicTrack,
    queue: List<MusicTrack>,
): List<MusicTrack> = queue.ifEmpty { listOf(lead) }

/** Where the song starts: the position the caller gave, zero included, else its saved place. */
internal suspend fun startAt(
    given: Long?,
    saved: suspend () -> Long,
): Long = given ?: saved()
