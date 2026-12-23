package io.github.aedev.flow.ui.screens.music

import android.net.Uri
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.PlaybackTarget

/*
 * Fork (ULTRA-019): what a tapped play hands the player. The list as it was shown is the queue,
 * whichever row started it, and each row plays from its own copy: a file on this device from its
 * media address, a download from its file, a feed episode from its own address; any other song
 * streams. A start position the caller gives, zero included, is where the song starts. A list
 * holding this device's files never crosses to a driven device, whose receiver would read a
 * sender-local id as one of its own files: it plays here whole, the driven device released.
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

/**
 * What a tapped play hands [EnhancedMusicPlayerManager.playTrack]: the queue as shown, every row's
 * own copy, where the song starts, and the lead's address. Composed here so the hand-off is
 * testable without the player; a place the caller gives, zero included, is never second-guessed.
 */
internal data class MusicPlayCall(
    val audioUrl: String,
    val queue: List<MusicTrack>,
    val startPositionMs: Long,
    val localUriOverrides: Map<String, Uri>,
)

/**
 * A play led by a device file, or from a list holding them: the lead plays its own copy's address,
 * and every row's copy travels in the overrides. The lead is also resolved when the list does not
 * name it.
 */
internal suspend fun localPlayCall(
    playStart: MusicPlayStart,
    lead: MusicTrack,
    activeQueue: List<MusicTrack>,
    startPositionMs: Long?,
): MusicPlayCall {
    val uris = playStart.rowUris(activeQueue + lead)
    return MusicPlayCall(
        audioUrl = uris[lead.videoId]?.toString() ?: "",
        queue = activeQueue,
        startPositionMs = startAt(startPositionMs) { playStart.resumePosition(lead) },
        localUriOverrides = uris,
    )
}

/**
 * A play that streams: the lead's address is its stream id, its own copy if any travels in the
 * overrides like every other row's.
 */
internal suspend fun streamPlayCall(
    playStart: MusicPlayStart,
    lead: MusicTrack,
    activeQueue: List<MusicTrack>,
    startPositionMs: Long?,
): MusicPlayCall {
    val uris = playStart.rowUris(activeQueue)
    return MusicPlayCall(
        audioUrl = "music://${lead.videoId}",
        queue = activeQueue,
        startPositionMs = startAt(startPositionMs) { playStart.resumePosition(lead) },
        localUriOverrides = uris,
    )
}

/** What a tapped play does with the device the user is driving. */
internal sealed interface PlayHandoff {
    /** Hand the driven device the shown list by id, starting at the tapped row. */
    data class Send(
        val ids: List<String>,
        val startIndex: Int,
    ) : PlayHandoff

    /**
     * Play here and stop driving the other device: the list holds this device's files, whose ids
     * the receiver would read as its own. Rows are never dropped to make the list sendable.
     */
    data object ReleaseTargetAndPlayHere : PlayHandoff

    /** Play here and keep driving the other device: an external song another device would look up wrong. */
    data object KeepTargetAndPlayHere : PlayHandoff
}

/**
 * Which [PlayHandoff] a tapped play is. A list with this device's files never crosses the handoff,
 * where the receiver would resolve a sender-local id to one of its own files.
 */
internal fun playHandoff(
    lead: MusicTrack,
    queue: List<MusicTrack>,
    leadIsExternal: Boolean,
    isDeviceFile: (String) -> Boolean,
): PlayHandoff {
    if (leadIsExternal) return PlayHandoff.KeepTargetAndPlayHere
    val shown = queue.ifEmpty { listOf(lead) }
    if (shown.any { isDeviceFile(it.videoId) }) return PlayHandoff.ReleaseTargetAndPlayHere
    val ids = shown.map { it.videoId }
    return PlayHandoff.Send(ids, ids.indexOf(lead.videoId).coerceAtLeast(0))
}

/**
 * Hands a tapped play to the device the user is driving when one can take it: the shown list by
 * id, starting at the tapped row. A list holding this device's files never crosses, and the driven
 * device is released instead: the receiver would read a sender-local id as one of its own files,
 * and rows are never dropped to make a list sendable.
 *
 * @return true when the driven device took the play, false when it plays here.
 */
internal fun handoffToTarget(
    lead: MusicTrack,
    queue: List<MusicTrack>,
    leadIsExternal: Boolean,
): Boolean {
    when (val handoff = playHandoff(lead, queue, leadIsExternal, LocalMediaIds::isLocal)) {
        is PlayHandoff.Send -> {
            PlaybackTarget.current?.let { remote ->
                remote.play(handoff.ids, handoff.startIndex, music = true)
                return true
            }
        }

        PlayHandoff.ReleaseTargetAndPlayHere -> {
            PlaybackTarget.current?.release()
        }

        PlayHandoff.KeepTargetAndPlayHere -> {
            Unit
        }
    }
    return false
}
