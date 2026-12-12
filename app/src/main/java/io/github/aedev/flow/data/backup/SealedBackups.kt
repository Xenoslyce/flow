package io.github.aedev.flow.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.BackupRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.profile.ActiveProfile
import io.github.aedev.flow.data.profile.ProfileSlices
import io.github.aedev.flow.data.scrobble.AudioscrobblerKeys
import io.github.aedev.flow.data.scrobble.ScrobbleAccount
import io.github.aedev.flow.data.scrobble.ScrobbleService
import io.github.aedev.flow.data.scrobble.ScrobbleStore
import io.github.aedev.flow.data.scrobble.ScrobbleWebhook
import io.github.aedev.flow.discord.DiscordSignInBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.PushbackInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sealed full backups (docs/ultra/encrypted-backups.md): the master backup and the open profile's sign-ins, sealed
 * with a passphrase by [BackupSeal]. The passphrase is never stored. Plain backups are untouched by this, except that
 * the automatic backup is a sealed one while the Encrypt backups switch ([BackupEncryption]) is on.
 */
@Singleton
class SealedBackups
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val slices: ProfileSlices,
        private val scrobbles: ScrobbleStore,
        private val preferences: PlayerPreferences,
        private val repository: BackupRepository,
        private val encryption: BackupEncryption,
    ) {
        /** Whether the file at [uri] is a sealed backup; false for a plain one or a file that can't be read. */
        suspend fun isSealed(uri: Uri): Boolean =
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        BackupSeal.isSealed(PushbackInputStream(input, BackupSeal.SNIFF_BYTES))
                    } ?: false
                }.getOrDefault(false)
            }

        /**
         * Seals a full backup into [uri]. Returns the profiles the master backup can't hold yet, as
         * [ProfileSlices.exportMaster] does. The plain master backup only ever exists in this app's own cache.
         */
        suspend fun export(
            uri: Uri,
            passphrase: CharArray,
        ): Result<List<String>> =
            sealFull(
                plainName = PLAIN_MASTER,
                key = {
                    val salt = BackupSeal.newSalt()
                    val derived = withContext(Dispatchers.Default) { BackupSeal.deriveKey(passphrase, salt) }
                    BackupKey(derived, salt, BackupSeal.Kdf.DEFAULT)
                },
                into = { write -> writeFile(uri, write) },
            )

        /**
         * While the Encrypt backups switch is on, seals a full backup into [folder] with the key it keeps, in place of
         * the plain automatic backup, and returns what [export] does; null while the switch is off. When the key no
         * longer opens on this phone it fails with [BackupKeyLostException] and writes nothing, so an automatic backup
         * never falls back to a plain file.
         */
        suspend fun exportToFolderIfOn(folder: Uri): Result<List<String>>? =
            exportIfOn { write -> repository.writeToFolder(folder, FOLDER_FILE_NAME, SEALED_MIME, write) }

        /** [exportToFolderIfOn] into the single file [uri], for the on-device test, which has no folder to pick. */
        internal suspend fun exportToFileIfOn(uri: Uri): Result<List<String>>? = exportIfOn { write -> writeFile(uri, write) }

        private suspend fun exportIfOn(into: suspend ((OutputStream) -> Unit) -> Result<Unit>): Result<List<String>>? =
            when (val kept = encryption.kept()) {
                KeptBackupKey.Off -> {
                    null
                }

                KeptBackupKey.Lost -> {
                    Result.failure(BackupKeyLostException())
                }

                is KeptBackupKey.Ready -> {
                    try {
                        sealFull(plainName = PLAIN_MASTER_AUTO, key = { kept.key }, into = into)
                    } finally {
                        kept.key.wipe()
                    }
                }
            }

        private fun writeFile(
            uri: Uri,
            write: (OutputStream) -> Unit,
        ): Result<Unit> =
            runCatching {
                write(context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open $uri"))
            }

        /** The master backup and the open profile's sign-ins, sealed under [key] and written by [into]. */
        private suspend fun sealFull(
            plainName: String,
            key: suspend () -> BackupKey,
            into: suspend ((OutputStream) -> Unit) -> Result<Unit>,
        ): Result<List<String>> =
            withContext(Dispatchers.IO) {
                val master = File(context.cacheDir, plainName)
                try {
                    val missing = slices.exportMaster(Uri.fromFile(master)).getOrElse { return@withContext Result.failure(it) }
                    val manifest = SealedManifest(signIns = signInsNow())
                    val sealWith = key()
                    try {
                        into { out ->
                            BackupSeal.sealing(out, sealWith.key, sealWith.salt, sealWith.kdf).use { sealed ->
                                SealedBundle.write(sealed, manifest, master)
                            }
                        }.getOrThrow()
                    } finally {
                        sealWith.wipe()
                    }
                    Result.success(missing)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The Backup page shows only that it failed; this says why. No secret is in a failure here.
                    Log.w(TAG, "Could not seal a full backup", e)
                    Result.failure(e)
                } finally {
                    master.delete()
                }
            }

        /**
         * Opens the sealed backup in [uri] into [masterOut] and returns its manifest. Every chunk is checked before
         * this returns, so a wrong passphrase or a damaged or cut file fails here, before anything on the phone
         * changes. The sign-ins are only ever in memory; the plain master backup is the one file written.
         */
        suspend fun open(
            uri: Uri,
            passphrase: CharArray,
            masterOut: File,
        ): Result<SealedManifest> =
            withContext(Dispatchers.IO) {
                try {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not read $uri")
                    val manifest =
                        input.use { source ->
                            val header = BackupSeal.readHeader(source)
                            val key = withContext(Dispatchers.Default) { BackupSeal.deriveKey(passphrase, header.salt, header.kdf) }
                            try {
                                BackupSeal.opening(source, header, key).use { plain ->
                                    SealedBundle.read(plain, masterOut).also {
                                        // The last chunk is only checked once it is read, so a cut file fails here.
                                        val rest = ByteArray(DRAIN_BUFFER)
                                        while (plain.read(rest) != -1) Unit
                                    }
                                }
                            } finally {
                                key.fill(0)
                            }
                        }
                    Result.success(manifest)
                } catch (e: CancellationException) {
                    masterOut.delete()
                    throw e
                } catch (e: Exception) {
                    masterOut.delete()
                    // A wrong passphrase or a damaged file is expected and shown as such; anything else is logged.
                    if (e !is SealedBackupException) Log.w(TAG, "Could not open a sealed backup", e)
                    Result.failure(e)
                }
            }

        /**
         * Puts [signIns] back when they belong to the open profile; false when they belong to another one. Secrets go
         * back through their own stores, so each is sealed again with this phone's Keystore.
         */
        suspend fun restoreSignIns(signIns: SealedSignIns): Boolean {
            val running = ActiveProfile.get(context)
            if (!signIns.belongsTo(running.id, running.isDefault)) return false
            signIns.accounts.forEach { account ->
                val service = ScrobbleService.entries.firstOrNull { it.name == account.service } ?: return@forEach
                scrobbles.setAccount(service, ScrobbleAccount(userName = account.userName, secret = account.secret))
            }
            if (signIns.ownApiKey.isNotBlank() || signIns.ownSecret.isNotBlank()) {
                scrobbles.setOwnKeys(signIns.ownKeyEnabled, AudioscrobblerKeys(signIns.ownApiKey, signIns.ownSecret))
            }
            scrobbles.setNowPlaying(signIns.nowPlaying)
            scrobbles.setScrobbleLocal(signIns.scrobbleLocal)
            scrobbles.setSendLikes(signIns.sendLikes)
            signIns.webhooks.forEach { scrobbles.saveWebhook(ScrobbleWebhook(id = it.id, name = it.name, url = it.url)) }
            if (signIns.sponsorBlockUserId.isNotBlank()) preferences.setSbUserId(signIns.sponsorBlockUserId)
            restoreTranslationKey(signIns.translationApiKey)
            signIns.discord?.let { DiscordSignInBackup.restore(context, it) }
            return true
        }

        /**
         * The master backup has already put the translation server back without its key. Saving the key goes through
         * the server's setter, which also turns the server on, so whether it was on is put back as it was.
         */
        private suspend fun restoreTranslationKey(key: String) {
            if (key.isBlank()) return
            val restored = preferences.translationSettings.first()
            val url = restored.serverUrl?.takeIf { it.isNotBlank() } ?: return
            preferences.setTranslationServer(restored.serverType, url, key)
            if (!restored.useServer) preferences.setTranslationUseServer(false)
        }

        private suspend fun signInsNow(): SealedSignIns {
            val running = ActiveProfile.get(context)
            val settings = scrobbles.current()
            return SealedSignIns(
                profileId = running.id,
                wasDefault = running.isDefault,
                accounts =
                    settings.accounts.map { (service, account) ->
                        SealedSignIns.Account(service = service.name, userName = account.userName, secret = account.secret)
                    },
                ownKeyEnabled = settings.ownKeyEnabled,
                ownApiKey = settings.ownKeys.apiKey,
                ownSecret = settings.ownKeys.secret,
                nowPlaying = settings.nowPlaying,
                scrobbleLocal = settings.scrobbleLocal,
                sendLikes = settings.sendLikes,
                webhooks = settings.webhooks.map { SealedSignIns.Webhook(id = it.id, name = it.name, url = it.url) },
                sponsorBlockUserId = preferences.sbUserId.first().orEmpty(),
                translationApiKey =
                    preferences.translationSettings
                        .first()
                        .apiKey
                        .orEmpty(),
                discord = DiscordSignInBackup.read(context),
            )
        }

        companion object {
            /** The plain master backup while it is being sealed or restored; it never leaves the app's cache. */
            const val PLAIN_MASTER = "sealed_master_plain.zip"

            /** The same for the automatic backup, which can run while a restore holds [PLAIN_MASTER]. */
            private const val PLAIN_MASTER_AUTO = "sealed_master_plain_auto.zip"

            /** The automatic backup's file while Encrypt backups is on; each one replaces the last, as plain ones do. */
            const val FOLDER_FILE_NAME = "flow_encrypted_backup.flowenc"
            private const val SEALED_MIME = "application/octet-stream"
            private const val DRAIN_BUFFER = 8 * 1024
            private const val TAG = "SealedBackups"
        }
    }
