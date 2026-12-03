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

    suspend fun save(prints: ListenFingerprints) {
        store.updateData { prints }
    }

    private companion object {
        const val FILE_NAME = "flow_listen_imports_v1.bin"
        const val MAGIC = 0x464c4849
        const val VERSION = 1
    }
}
