package io.github.aedev.flow.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.KeystoreSecretBox
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

private val Context.backupEncryptionStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_backup_encryption",
    scope = StoreScope.DEVICE,
)

/** A sealing key for backups, with the salt and cost that derived it. [wipe] it once it has been used. */
class BackupKey internal constructor(
    internal val key: ByteArray,
    internal val salt: ByteArray,
    internal val kdf: BackupSeal.Kdf,
) {
    fun wipe() = key.fill(0)
}

/** What the Encrypt backups switch holds right now. */
sealed interface KeptBackupKey {
    data object Off : KeptBackupKey

    /** On, but the key no longer opens on this phone (its Keystore lost it), so the passphrase is needed again. */
    data object Lost : KeptBackupKey

    class Ready(
        val key: BackupKey,
    ) : KeptBackupKey
}

/** The switch is on and its key no longer opens here. Nothing was written: an automatic backup never goes out plain. */
class BackupKeyLostException : IOException("The encrypted backups key no longer opens on this phone.")

/** Locks the kept key with a key that never leaves this phone. */
internal interface BackupKeyLock {
    fun lock(plain: ByteArray): String

    /** The bytes [lock] locked, or null when they no longer open here. */
    fun unlock(stored: String): ByteArray?
}

internal object KeystoreBackupKeyLock : BackupKeyLock {
    override fun lock(plain: ByteArray): String = KeystoreSecretBox.sealBytes(plain)

    override fun unlock(stored: String): ByteArray? = KeystoreSecretBox.openBytes(stored)
}

/**
 * The Encrypt backups switch (docs/ultra/encrypted-backups.md). While it is on, the automatic backup is a sealed full
 * backup. The passphrase is asked for once, when the switch is turned on, and is never kept: what is kept is the key
 * Argon2id derived from it, with its salt and cost, locked with this phone's Keystore. So a scheduled backup is sealed
 * without asking, and the passphrase still opens it on any phone.
 *
 * Both settings live in a store of their own on this phone, so a backup or a sync never carries them, and a restore
 * can't turn the switch on or off.
 */
@Singleton
class BackupEncryption internal constructor(
    private val store: DataStore<Preferences>,
    private val lock: BackupKeyLock,
    // The cost a new key is derived at; tests pass a cheaper one so they stay quick.
    private val kdf: BackupSeal.Kdf = BackupSeal.Kdf.DEFAULT,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.applicationContext.backupEncryptionStore, KeystoreBackupKeyLock)

    enum class Status { OFF, ON, NEEDS_PASSPHRASE }

    val status: Flow<Status> =
        store.data
            .map { prefs ->
                when (val kept = read(prefs)) {
                    KeptBackupKey.Off -> Status.OFF
                    KeptBackupKey.Lost -> Status.NEEDS_PASSPHRASE
                    is KeptBackupKey.Ready -> Status.ON.also { kept.key.wipe() }
                }
            }.distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    /** Turns the switch on with a key derived from [passphrase], which is wiped. Slow on purpose, so it runs off the main thread. */
    suspend fun turnOn(passphrase: CharArray) {
        val locked =
            withContext(Dispatchers.Default) {
                val salt = BackupSeal.newSalt()
                val key =
                    try {
                        BackupSeal.deriveKey(passphrase, salt, kdf)
                    } finally {
                        passphrase.fill(Char.MIN_VALUE)
                    }
                val plain = encode(key, salt, kdf)
                try {
                    lock.lock(plain)
                } finally {
                    key.fill(0)
                    plain.fill(0)
                }
            }
        store.edit { prefs ->
            prefs[KEY_ON] = true
            prefs[KEY_KEPT] = locked
        }
    }

    /** Turns the switch off and forgets the key. */
    suspend fun turnOff() {
        store.edit { prefs ->
            prefs.remove(KEY_ON)
            prefs.remove(KEY_KEPT)
        }
    }

    /** The key to seal an automatic backup with now; the caller wipes a [KeptBackupKey.Ready] key once it is used. */
    suspend fun kept(): KeptBackupKey {
        val prefs = store.data.first()
        return withContext(Dispatchers.Default) { read(prefs) }
    }

    private fun read(prefs: Preferences): KeptBackupKey {
        if (prefs[KEY_ON] != true) return KeptBackupKey.Off
        val plain = prefs[KEY_KEPT]?.let(lock::unlock) ?: return KeptBackupKey.Lost
        return try {
            decode(plain)?.let(KeptBackupKey::Ready) ?: KeptBackupKey.Lost
        } finally {
            plain.fill(0)
        }
    }

    internal companion object {
        private const val FORMAT: Byte = 1
        private const val ENCODED_BYTES = 1 + 4 + 1 + 1 + BackupSeal.SALT_BYTES + BackupSeal.KEY_BYTES
        val KEY_ON = booleanPreferencesKey("encrypt_backups")
        val KEY_KEPT = stringPreferencesKey("encrypt_backups_key")

        fun encode(
            key: ByteArray,
            salt: ByteArray,
            kdf: BackupSeal.Kdf,
        ): ByteArray =
            ByteBuffer
                .allocate(ENCODED_BYTES)
                .put(FORMAT)
                .putInt(kdf.memoryKib)
                .put(kdf.passes.toByte())
                .put(kdf.lanes.toByte())
                .put(salt)
                .put(key)
                .array()

        /** The kept key, or null when [plain] isn't one this version wrote (a newer format, or a damaged value). */
        fun decode(plain: ByteArray): BackupKey? {
            if (plain.size != ENCODED_BYTES || plain[0] != FORMAT) return null
            val buffer = ByteBuffer.wrap(plain, 1, ENCODED_BYTES - 1)
            val kdf =
                runCatching {
                    BackupSeal.Kdf(memoryKib = buffer.int, passes = buffer.get().toInt(), lanes = buffer.get().toInt())
                }.getOrNull() ?: return null
            val salt = ByteArray(BackupSeal.SALT_BYTES).also { buffer.get(it) }
            val key = ByteArray(BackupSeal.KEY_BYTES).also { buffer.get(it) }
            return BackupKey(key, salt, kdf)
        }
    }
}
