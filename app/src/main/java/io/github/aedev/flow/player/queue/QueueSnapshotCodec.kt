package io.github.aedev.flow.player.queue

import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class SnapshotReject {
    JSON,
    FORMAT,
    VERSION,
    LEASE,
    REVISION,
    ENTRY_IDS,
    ENTRY_COUNT,
    ENTRY_TRACK,
    ENTRY_OWNER,
    ENTRY_MODE,
    ENTRY_PICK_DUP,
    CURRENT,
}

sealed interface SnapshotDecode {
    data class Decoded(
        val snapshot: QueueSnapshot,
    ) : SnapshotDecode

    data class Rejected(
        val reject: SnapshotReject,
    ) : SnapshotDecode
}

@Serializable
private data class StoredStationClaim(
    val stationId: String,
    val generation: Long,
)

@Serializable
private data class StoredLease(
    val profileId: String,
    val queueId: String,
    val sessionId: String,
    val stationClaim: StoredStationClaim? = null,
)

@Serializable
private data class StoredOccurrence(
    val occurrenceId: Long,
    val track: MusicTrack,
    val playable: MusicTrack,
    val owner: StoredLease? = null,
    val pickId: Long? = null,
    val mode: String,
)

@Serializable
private data class StoredSnapshot(
    val format: String = QueueSnapshotCodec.FORMAT,
    val version: Int = QueueSnapshotCodec.VERSION,
    val lease: StoredLease,
    val revision: Long,
    val laneGeneration: Long,
    val current: Long? = null,
    val entries: List<StoredOccurrence>,
)

/**
 * Versioned JSON envelope for [QueueSnapshot] (ULTRA-024 Q1, Astra §1): one envelope with the
 * lease, revision, lane generation, current occurrence and every occurrence's stable id, logical
 * and playable track, owner lease, pick id and mode. Decoding validates before any state is used,
 * so a corrupt or mismatched envelope is rejected instead of guessed at.
 */
object QueueSnapshotCodec {
    const val FORMAT = "flow.queue.occurrences"
    const val VERSION = 1
    private const val MAX_ENTRIES = 10_000

    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun encode(snapshot: QueueSnapshot): String = json.encodeToString(snapshot.stored())

    fun decode(text: String): SnapshotDecode {
        val stored =
            runCatching { json.decodeFromString<StoredSnapshot>(text) }.getOrElse {
                return SnapshotDecode.Rejected(SnapshotReject.JSON)
            }
        return validate(stored)
    }

    private fun validate(stored: StoredSnapshot): SnapshotDecode {
        if (stored.format != FORMAT) return SnapshotDecode.Rejected(SnapshotReject.FORMAT)
        if (stored.version != VERSION) return SnapshotDecode.Rejected(SnapshotReject.VERSION)
        val lease = stored.lease.domain() ?: return SnapshotDecode.Rejected(SnapshotReject.LEASE)
        if (!validLease(lease)) return SnapshotDecode.Rejected(SnapshotReject.LEASE)
        if (stored.revision < 0L || stored.laneGeneration < 0L) return SnapshotDecode.Rejected(SnapshotReject.REVISION)
        if (stored.entries.size > MAX_ENTRIES) return SnapshotDecode.Rejected(SnapshotReject.ENTRY_COUNT)

        val ids = HashSet<Long>()
        val picks = HashSet<Long>()
        val entries = ArrayList<QueueOccurrence>(stored.entries.size)
        for (entry in stored.entries) {
            if (entry.occurrenceId <= 0L || !ids.add(entry.occurrenceId)) return SnapshotDecode.Rejected(SnapshotReject.ENTRY_IDS)
            if (entry.track.videoId.isBlank() || entry.playable.videoId.isBlank()) {
                return SnapshotDecode.Rejected(SnapshotReject.ENTRY_TRACK)
            }
            val owner = entry.owner?.domain()
            if (entry.owner != null && owner == null) return SnapshotDecode.Rejected(SnapshotReject.LEASE)
            if (owner != null && owner != lease) return SnapshotDecode.Rejected(SnapshotReject.ENTRY_OWNER)
            val mode =
                runCatching { OccurrenceMode.valueOf(entry.mode) }.getOrNull()
                    ?: return SnapshotDecode.Rejected(SnapshotReject.ENTRY_MODE)
            val manual = owner == null
            if (manual != (mode == OccurrenceMode.MANUAL)) return SnapshotDecode.Rejected(SnapshotReject.ENTRY_MODE)
            entry.pickId?.let { pickId ->
                if (manual || !picks.add(pickId)) return SnapshotDecode.Rejected(SnapshotReject.ENTRY_PICK_DUP)
            }
            entries +=
                QueueOccurrence(
                    occurrenceId = entry.occurrenceId,
                    track = entry.track,
                    playable = entry.playable,
                    owner = owner,
                    pickId = entry.pickId,
                    mode = mode,
                )
        }
        stored.current?.let { if (it !in ids) return SnapshotDecode.Rejected(SnapshotReject.CURRENT) }
        return SnapshotDecode.Decoded(
            QueueSnapshot(
                lease = lease,
                revision = stored.revision,
                laneGeneration = stored.laneGeneration,
                entries = entries,
                occurrenceOfCurrent = stored.current,
            ),
        )
    }

    private fun validLease(lease: QueueLease): Boolean =
        lease.profileId.isNotBlank() &&
            lease.queueId.isNotBlank() &&
            lease.sessionId.isNotBlank() &&
            lease.stationClaim?.let { it.stationId.isNotBlank() && it.generation >= 0L } != false

    private fun QueueSnapshot.stored() =
        StoredSnapshot(
            lease = lease.stored(),
            revision = revision,
            laneGeneration = laneGeneration,
            current = occurrenceOfCurrent,
            entries = entries.map { it.stored() },
        )

    private fun QueueLease.stored() =
        StoredLease(
            profileId = profileId,
            queueId = queueId,
            sessionId = sessionId,
            stationClaim = stationClaim?.let { StoredStationClaim(it.stationId, it.generation) },
        )

    private fun QueueOccurrence.stored() =
        StoredOccurrence(
            occurrenceId = occurrenceId,
            track = track,
            playable = playable,
            owner = owner?.stored(),
            pickId = pickId,
            mode = mode.name,
        )

    private fun StoredLease.domain() =
        QueueLease(
            profileId = profileId,
            queueId = queueId,
            sessionId = sessionId,
            stationClaim = stationClaim?.let { StationClaim(it.stationId, it.generation) },
        )
}
