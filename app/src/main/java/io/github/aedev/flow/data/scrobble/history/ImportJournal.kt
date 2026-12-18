package io.github.aedev.flow.data.scrobble.history

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Write-ahead journal for one history import (ULTRA-038): before the merge lands, the store
 * persists the fingerprint delta about to be learned plus a snapshot of the brain as it was.
 * After an interrupted import the next learn() recovers deterministically:
 * fingerprints already hold the delta (merge and print-save both landed) -> discard the journal;
 * otherwise the merge may be half-applied -> restore the snapshot and learn afresh.
 */
internal data class ImportJournal(
    val delta: LongArray,
    val brainSnapshot: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is ImportJournal && delta.contentEquals(other.delta) && brainSnapshot.contentEquals(other.brainSnapshot)

    override fun hashCode(): Int = 31 * delta.contentHashCode() + brainSnapshot.contentHashCode()
}

internal enum class ImportRecovery {
    NONE,

    /** Merge and fingerprint save both landed; the journal is stale. */
    DISCARD_JOURNAL,

    /** Merge may be half-applied; restore the snapshot before learning anything. */
    RESTORE_SNAPSHOT,
}

internal fun importRecovery(
    journal: ImportJournal?,
    prints: ListenFingerprints,
): ImportRecovery =
    when {
        journal == null -> ImportRecovery.NONE
        journal.delta.all { prints.containsHash(it) } -> ImportRecovery.DISCARD_JOURNAL
        else -> ImportRecovery.RESTORE_SNAPSHOT
    }

internal object ImportJournalCodec {
    private const val MAGIC = 0x46494f55 // "FIOU"
    private const val VERSION = 1
    private const val MAX_DELTA = 4_000_000
    private const val MAX_SNAPSHOT_BYTES = 256 * 1024 * 1024

    fun encode(journal: ImportJournal): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val gzip = GZIPOutputStream(bytes)
        val data = DataOutputStream(gzip)
        data.writeInt(MAGIC)
        data.writeInt(VERSION)
        data.writeInt(journal.delta.size)
        journal.delta.forEach(data::writeLong)
        data.writeInt(journal.brainSnapshot.size)
        data.write(journal.brainSnapshot)
        data.flush()
        gzip.finish()
        return bytes.toByteArray()
    }

    /** Null on any unreadable journal: a torn write means the merge never started (journal precedes it). */
    fun decode(input: InputStream): ImportJournal? =
        try {
            val data = DataInputStream(GZIPInputStream(input))
            if (data.readInt() != MAGIC || data.readInt() != VERSION) {
                null
            } else {
                val count = data.readInt()
                if (count !in 0..MAX_DELTA) {
                    null
                } else {
                    val delta = LongArray(count) { data.readLong() }
                    val snapshotSize = data.readInt()
                    if (snapshotSize !in 0..MAX_SNAPSHOT_BYTES) {
                        null
                    } else {
                        val snapshot = ByteArray(snapshotSize)
                        data.readFully(snapshot)
                        ImportJournal(delta, snapshot)
                    }
                }
            }
        } catch (_: IOException) {
            null
        }

    fun writeTo(
        journal: ImportJournal,
        output: OutputStream,
    ) {
        output.write(encode(journal))
    }
}
