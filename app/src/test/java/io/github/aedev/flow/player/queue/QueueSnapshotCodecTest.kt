package io.github.aedev.flow.player.queue

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Versioned occurrence snapshot envelope (ULTRA-024 Q1): valid snapshots round-trip; corrupt or mismatched ones reject. */
class QueueSnapshotCodecTest {
    private fun track(
        id: String,
        title: String = id,
    ) = MusicTrack(videoId = id, title = title, artist = "Artist", thumbnailUrl = "", duration = 180)

    private val lease = QueueLease("profile", "queue", "session", StationClaim("station-1", 3))

    private fun validSnapshot(): QueueSnapshot {
        val model = QueueOccurrenceModel.create(lease)
        val manual = model.insertManual(track("m"))
        model.admit(
            model.ticket(1),
            listOf(QueuePick(pickId = 7, track = track("r"), playable = track("alt"))),
            expectedRevision = model.revision,
        )
        model.setCurrent(manual)
        return model.snapshot()
    }

    private fun rejected(snapshot: QueueSnapshot): SnapshotReject {
        val decoded = QueueSnapshotCodec.decode(QueueSnapshotCodec.encode(snapshot))
        check(decoded is SnapshotDecode.Rejected) { "expected rejection, got $decoded" }
        return decoded.reject
    }

    @Test
    fun `a valid station snapshot round-trips with identity, owner, playable copy and current`() {
        val snapshot = validSnapshot()

        val decoded = QueueSnapshotCodec.decode(QueueSnapshotCodec.encode(snapshot))

        check(decoded is SnapshotDecode.Decoded)
        assertThat(decoded.snapshot).isEqualTo(snapshot)
        assertThat(
            decoded.snapshot.entries
                .first { it.pickId == 7L }
                .mode,
        ).isEqualTo(OccurrenceMode.STATION)
        assertThat(
            decoded.snapshot.entries
                .first { it.pickId == 7L }
                .playable.videoId,
        ).isEqualTo("alt")
        assertThat(QueueOccurrenceModel.restore(decoded.snapshot).snapshot()).isEqualTo(snapshot)
    }

    @Test
    fun `envelope format, version and json must be supported before use`() {
        val encoded = QueueSnapshotCodec.encode(validSnapshot())

        assertThat(QueueSnapshotCodec.decode("{oops")).isEqualTo(SnapshotDecode.Rejected(SnapshotReject.JSON))
        assertThat(QueueSnapshotCodec.decode(encoded.replace("flow.queue.occurrences", "other"))).isEqualTo(
            SnapshotDecode.Rejected(SnapshotReject.FORMAT),
        )
        assertThat(QueueSnapshotCodec.decode(encoded.replace("\"version\":1", "\"version\":2"))).isEqualTo(
            SnapshotDecode.Rejected(SnapshotReject.VERSION),
        )
    }

    @Test
    fun `corrupt lease, revision, ids, tracks, owners, modes and picks are rejected`() {
        val snapshot = validSnapshot()
        val manual = snapshot.entries.first { it.mode == OccurrenceMode.MANUAL }
        val owned = snapshot.entries.first { it.pickId == 7L }

        assertThat(rejected(snapshot.copy(lease = lease.copy(profileId = "")))).isEqualTo(SnapshotReject.LEASE)
        assertThat(rejected(snapshot.copy(revision = -1L))).isEqualTo(SnapshotReject.REVISION)
        assertThat(rejected(snapshot.copy(entries = snapshot.entries + manual))).isEqualTo(SnapshotReject.ENTRY_IDS)
        assertThat(rejected(snapshot.copy(occurrenceOfCurrent = 999L))).isEqualTo(SnapshotReject.CURRENT)
        assertThat(rejected(snapshot.copy(entries = listOf(manual.copy(track = track("")), owned))))
            .isEqualTo(SnapshotReject.ENTRY_TRACK)
        assertThat(rejected(snapshot.copy(entries = listOf(manual, owned.copy(owner = lease.copy(queueId = "other"))))))
            .isEqualTo(SnapshotReject.ENTRY_OWNER)
        assertThat(rejected(snapshot.copy(entries = listOf(manual.copy(owner = lease), owned))))
            .isEqualTo(SnapshotReject.ENTRY_MODE)
        assertThat(rejected(snapshot.copy(entries = listOf(manual, owned.copy(pickId = 7L), owned.copy(occurrenceId = 99L)))))
            .isEqualTo(SnapshotReject.ENTRY_PICK_DUP)
    }
}
