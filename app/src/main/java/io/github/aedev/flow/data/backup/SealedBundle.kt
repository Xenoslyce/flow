package io.github.aedev.flow.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The sign-ins of the profile that was open when a sealed backup was made, in the clear, so they only ever travel
 * inside the sealed file: scrobbling, Discord, the SponsorBlock user id and the translation server's key. Every
 * value is a session key, token or API key, never a password; the WebDAV and proxy logins stay on the phone.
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
    val sponsorBlockUserId: String = "",
    val translationApiKey: String = "",
    val discord: Discord? = null,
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

    /** The Discord presence link: the tokens Discord gave at sign-in, the account it showed, and whether it was on. */
    @Serializable
    data class Discord(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtEpochSeconds: Long,
        val accountLabel: String? = null,
        val enabled: Boolean = false,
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
    ): SealedManifest = bundle.inputStream().use { read(it, masterOut) }

    /**
     * Reads a bundle from [input], which stays open, giving back its manifest and copying its master backup to
     * [masterOut]. Streamed, so the sign-ins in the manifest are only ever in memory, never in a file.
     */
    fun read(
        input: InputStream,
        masterOut: File,
    ): SealedManifest {
        // Not closed: closing it would close [input], which the caller still reads to its end.
        val zip = ZipInputStream(input)
        var manifest: SealedManifest? = null
        var master = false
        while (true) {
            val entry = zip.nextEntry ?: break
            when (entry.name) {
                MANIFEST -> {
                    val read = json.decodeFromString(SealedManifest.serializer(), zip.readBytes().toString(Charsets.UTF_8))
                    if (read.version > VERSION) {
                        throw SealedBackupException(SealedBackupException.Reason.NEWER, "The sealed backup was made by a newer app.")
                    }
                    manifest = read
                }

                MASTER -> {
                    masterOut.outputStream().use { zip.copyTo(it) }
                    master = true
                }
            }
        }
        if (!master) throw unreadable("The sealed backup has no master backup.")
        return manifest ?: throw unreadable("The sealed backup has no manifest.")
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
