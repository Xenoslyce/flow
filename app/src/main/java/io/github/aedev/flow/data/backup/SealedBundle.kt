package io.github.aedev.flow.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The scrobble sign-ins of the profile that was open when a sealed backup was made, in the clear, so they only ever
 * travel inside the sealed file. [secret] values are session keys and tokens, never passwords.
 */
@Serializable
data class SealedSignIns(
    val profileId: String,
    val wasDefault: Boolean,
    val accounts: List<Account> = emptyList(),
    val ownKeyEnabled: Boolean = false,
    val ownApiKey: String = "",
    val ownSecret: String = "",
    val nowPlaying: Boolean = true,
    val scrobbleLocal: Boolean = true,
    val sendLikes: Boolean = false,
    val webhooks: List<Webhook> = emptyList(),
) {
    @Serializable
    data class Account(
        val service: String,
        val userName: String,
        val secret: String,
    )

    @Serializable
    data class Webhook(
        val id: String,
        val name: String,
        val url: String,
    )

    /** Whether these belong in the profile now running: the backup's Default goes to this device's Default. */
    fun belongsTo(
        runningId: String,
        runningIsDefault: Boolean,
    ): Boolean = if (wasDefault) runningIsDefault else runningId == profileId
}

@Serializable
data class SealedManifest(
    val version: Int = SealedBundle.VERSION,
    val signIns: SealedSignIns? = null,
)

/**
 * What goes inside a sealed backup: a plain zip holding the manifest (with the sign-ins) and the master backup
 * exactly as an unsealed one is written, so restoring the master part goes through the same code as ever.
 */
object SealedBundle {
    const val VERSION = 1
    private const val MANIFEST = "flow-sealed.json"
    private const val MASTER = "master.zip"
    private val json =
        Json {
            ignoreUnknownKeys = true
            // The version is written even at its default, so a later app never mistakes an old file for its own.
            encodeDefaults = true
        }

    /** Writes [manifest] and the master backup in [master] to [out], which stays open. */
    fun write(
        out: OutputStream,
        manifest: SealedManifest,
        master: File,
    ) {
        val zip = ZipOutputStream(NonClosing(out))
        // The master backup is a zip already, so a second deflate only costs time.
        zip.setLevel(Deflater.NO_COMPRESSION)
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(json.encodeToString(SealedManifest.serializer(), manifest).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry(MASTER))
        master.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
        zip.finish()
        zip.close()
    }

    /** Reads the manifest of the bundle in [bundle] and copies its master backup to [masterOut]. */
    fun read(
        bundle: File,
        masterOut: File,
    ): SealedManifest =
        ZipFile(bundle).use { zip ->
            val manifestEntry = zip.getEntry(MANIFEST) ?: throw unreadable("The sealed backup has no manifest.")
            val manifest =
                zip.getInputStream(manifestEntry).use { input ->
                    json.decodeFromString(SealedManifest.serializer(), input.readBytes().toString(Charsets.UTF_8))
                }
            if (manifest.version > VERSION) {
                throw SealedBackupException(SealedBackupException.Reason.NEWER, "The sealed backup was made by a newer app.")
            }
            val masterEntry = zip.getEntry(MASTER) ?: throw unreadable("The sealed backup has no master backup.")
            zip.getInputStream(masterEntry).use { input -> masterOut.outputStream().use { input.copyTo(it) } }
            manifest
        }

    private fun unreadable(message: String) = SealedBackupException(SealedBackupException.Reason.NOT_SEALED, message)

    private class NonClosing(
        out: OutputStream,
    ) : java.io.FilterOutputStream(out) {
        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) = out.write(b, off, len)

        override fun close() = out.flush()
    }
}
