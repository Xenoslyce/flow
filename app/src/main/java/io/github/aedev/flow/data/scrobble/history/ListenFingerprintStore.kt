package io.github.aedev.flow.data.scrobble.history

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.first
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Fork: keeps [ListenFingerprints] beside the music brain, in the profile's private files. */
internal class ListenFingerprintStore(
    private val appContext: Context,
) {
    // A million plays is 8 MB of numbers; JSON would be four times that, so the store is binary.
    private object PrintSerializer : Serializer<ListenFingerprints> {
        override val defaultValue = ListenFingerprints()

        override suspend fun readFrom(input: InputStream): ListenFingerprints =
            try {
                val data = DataInputStream(GZIPInputStream(input))
                if (data.readInt() != MAGIC || data.readInt() != VERSION) throw CorruptionException("Not an import fingerprint file")
                val plays = data.readInt()
                val count = data.readInt()
                if (count !in 0..ListenFingerprints.MAX_PRINTS) throw CorruptionException("Fingerprint count out of range")
                ListenFingerprints(LongArray(count) { data.readLong() }, plays)
            } catch (e: IOException) {
                throw CorruptionException("Unreadable import fingerprints", e)
            }

        override suspend fun writeTo(
            t: ListenFingerprints,
            output: OutputStream,
        ) {
            val gzip = GZIPOutputStream(output)
            val data = DataOutputStream(gzip)
            data.writeInt(MAGIC)
            data.writeInt(VERSION)
            data.writeInt(t.importedPlays)
            data.writeInt(t.size)
            t.prints.forEach(data::writeLong)
            data.flush()
            gzip.finish()
        }
    }

    private val store: DataStore<ListenFingerprints> by lazy {
        DataStoreFactory.create(
            serializer = PrintSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { ListenFingerprints() },
            produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, FILE_NAME) },
        )
    }

    suspend fun current(): ListenFingerprints = store.data.first()

    suspend fun encodePrints(prints: ListenFingerprints): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        PrintSerializer.writeTo(prints, out)
        return out.toByteArray()
    }

    suspend fun decodePrints(bytes: ByteArray): ListenFingerprints? =
        runCatching { PrintSerializer.readFrom(bytes.inputStream()) }.getOrNull()

    internal fun generationFiles(): LedgerGenerationFiles =
        LedgerGenerationFiles(java.io.File(journalFile(FILE_NAME).parentFile, "flow_ledger_generations"))

    suspend fun save(prints: ListenFingerprints) {
        store.updateData { prints }
    }

    /** The store file as backup bytes, or null when no import has happened yet. */
    suspend fun exportBytes(): ByteArray? {
        val file = journalFile(FILE_NAME)
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    /** Replaces the store from backup bytes; the DataStore re-reads its file on next access. */
    suspend fun importBytes(bytes: ByteArray) {
        // Validate through the serializer so a corrupt backup entry cannot poison the store.
        val parsed =
            try {
                PrintSerializer.readFrom(bytes.inputStream())
            } catch (_: Exception) {
                return
            }
        store.updateData { parsed }
    }

    /** Persists the write-ahead journal (atomic replace: torn writes read back as absent). */
    suspend fun writeJournal(journal: ImportJournal) {
        val target = journalFile(JOURNAL_NAME)
        target.parentFile?.mkdirs()
        val tmp = journalFile("$JOURNAL_NAME.tmp")
        tmp.writeBytes(ImportJournalCodec.encode(journal))
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    /** A journal file exists but cannot be decoded: fail closed instead of treating it as absent. */
    sealed interface JournalState {
        data object Absent : JournalState

        data object Corrupt : JournalState

        data class Valid(
            val journal: ImportJournal,
        ) : JournalState
    }

    suspend fun readJournalState(): JournalState {
        val file = journalFile(JOURNAL_NAME)
        if (!file.isFile) return JournalState.Absent
        val journal =
            runCatching { file.inputStream().use { ImportJournalCodec.decode(it) } }.getOrNull()
                ?: return JournalState.Corrupt
        return JournalState.Valid(journal)
    }

    suspend fun readJournal(): ImportJournal? = (readJournalState() as? JournalState.Valid)?.journal

    suspend fun clearJournal() {
        runCatching { journalFile(JOURNAL_NAME).delete() }
    }

    /** Brain bytes from before the first ledgered import; the base batch removal rebuilds from. */
    suspend fun baseSnapshot(): ByteArray? {
        val file = journalFile(BASE_SNAPSHOT_NAME)
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    suspend fun saveBaseSnapshot(bytes: ByteArray) {
        val target = journalFile(BASE_SNAPSHOT_NAME)
        target.parentFile?.mkdirs()
        val tmp = journalFile("$BASE_SNAPSHOT_NAME.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    private fun journalFile(name: String) =
        java.io.File(ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, FILE_NAME).parentFile, name)

    private companion object {
        const val FILE_NAME = "flow_listen_imports_v1.bin"
        const val JOURNAL_NAME = "flow_listen_imports_journal.bin"
        const val BASE_SNAPSHOT_NAME = "flow_import_ledger_base.brain"
        const val MAGIC = 0x464c4849
        const val VERSION = 1
    }
}
