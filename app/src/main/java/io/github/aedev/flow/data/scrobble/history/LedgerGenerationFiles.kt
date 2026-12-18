package io.github.aedev.flow.data.scrobble.history

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Immutable generation files for the ledger writer (ULTRA-044): brain, fingerprints and the
 * epoch base snapshot, written to temp files, synced and renamed. A committed generation is only
 * referenced by the Room pointer; any other file is staging debris and safe to clean.
 */
internal class LedgerGenerationFiles(
    private val root: File,
) {
    fun brainFile(generationId: String): File = File(root, "gen_$generationId.brain")

    fun fingerprintsFile(generationId: String): File = File(root, "gen_$generationId.fingerprints")

    fun baseFile(epoch: String): File = File(root, "base_$epoch.brain")

    fun writeBrain(
        generationId: String,
        bytes: ByteArray,
    ) = writeAtomic(brainFile(generationId), bytes)

    fun writeFingerprints(
        generationId: String,
        bytes: ByteArray,
    ) = writeAtomic(fingerprintsFile(generationId), bytes)

    fun writeBase(
        epoch: String,
        bytes: ByteArray,
    ) = writeAtomic(baseFile(epoch), bytes)

    fun readBrain(generationId: String): ByteArray? = read(brainFile(generationId))

    fun readFingerprints(generationId: String): ByteArray? = read(fingerprintsFile(generationId))

    fun readBase(epoch: String): ByteArray? = read(baseFile(epoch))

    fun deleteGeneration(generationId: String) {
        brainFile(generationId).delete()
        fingerprintsFile(generationId).delete()
    }

    /** Deletes staged debris and superseded generations, keeping only the committed one. */
    fun cleanupExcept(
        generationId: String,
        epoch: String,
    ) {
        val keep = setOf(brainFile(generationId).name, fingerprintsFile(generationId).name, baseFile(epoch).name)
        root.listFiles()?.forEach { file ->
            if (file.name !in keep) file.delete()
        }
    }

    private fun writeAtomic(
        target: File,
        bytes: ByteArray,
    ) {
        root.mkdirs()
        val tmp = File(root, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun read(file: File): ByteArray? = if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
