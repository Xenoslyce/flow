package io.github.aedev.flow.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.random.Random

/**
 * The Encrypt backups switch (Flow Ultra, docs/ultra/encrypted-backups.md): what it keeps, and that a backup sealed
 * with the kept key opens with the passphrase alone, as it must on another phone. The Keystore is stood in for by a
 * lock that can be told to stop opening, as a phone's Keystore does when it loses the key.
 */
class BackupEncryptionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val job = Job()
    private val file by lazy { folder.newFile("fork_backup_encryption.preferences_pb").apply { delete() } }
    private val store: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job), produceFile = { file })
    }
    private val lock = StandInLock()

    // The cheapest cost the reader accepts, so the tests stay quick; one test runs the app's own cost.
    private val cheap = BackupSeal.Kdf(memoryKib = BackupSeal.Kdf.MIN_MEMORY_KIB, passes = 1, lanes = 1)
    private val encryption by lazy { BackupEncryption(store, lock, cheap) }

    @After
    fun tearDown() = job.cancel()

    @Test
    fun `off until turned on`() =
        runBlocking {
            assertThat(encryption.kept()).isEqualTo(KeptBackupKey.Off)
            assertThat(encryption.status.first()).isEqualTo(BackupEncryption.Status.OFF)
            assertThat(store.data.first().asMap()).isEmpty()
        }

    @Test
    fun `a backup sealed with the kept key opens with the passphrase alone`() =
        runBlocking {
            encryption.turnOn(PASSPHRASE.toCharArray())
            val plain = Random(1).nextBytes(BackupSeal.CHUNK * 2 + 99)

            val sealed = sealWithKept(plain)

            assertThat(openWith(PASSPHRASE, sealed)).isEqualTo(plain)
            assertThat(BackupSeal.readHeader(ByteArrayInputStream(sealed)).kdf).isEqualTo(cheap)
            assertThat(encryption.status.first()).isEqualTo(BackupEncryption.Status.ON)
        }

    @Test
    fun `the app's own cost round trips too`() =
        runBlocking {
            val atAppCost = BackupEncryption(store, lock)
            atAppCost.turnOn(PASSPHRASE.toCharArray())
            val ready = atAppCost.kept() as KeptBackupKey.Ready
            val out = ByteArrayOutputStream()
            try {
                BackupSeal.sealing(out, ready.key.key, ready.key.salt, ready.key.kdf).use { it.write(PAYLOAD) }
            } finally {
                ready.key.wipe()
            }

            assertThat(BackupSeal.readHeader(ByteArrayInputStream(out.toByteArray())).kdf).isEqualTo(BackupSeal.Kdf.DEFAULT)
            assertThat(openWith(PASSPHRASE, out.toByteArray())).isEqualTo(PAYLOAD)
        }

    @Test
    fun `the passphrase is wiped and never stored, and only the two settings are kept`() =
        runBlocking {
            val passphrase = PASSPHRASE.toCharArray()
            encryption.turnOn(passphrase)

            assertThat(passphrase.all { it == Char.MIN_VALUE }).isTrue()
            val kept =
                store.data
                    .first()
                    .asMap()
                    .mapKeys { it.key.name }
            assertThat(kept.keys).containsExactly("encrypt_backups", "encrypt_backups_key")
            assertThat(kept["encrypt_backups"]).isEqualTo(true)
            assertThat(kept["encrypt_backups_key"] as String).startsWith(StandInLock.PREFIX)
            val onDisk = String(file.readBytes(), Charsets.ISO_8859_1)
            assertThat(onDisk).doesNotContain(PASSPHRASE)
            // What reached the lock is the derived key, its salt and cost: not the passphrase in any form.
            val locked = lock.lockedBytes.single()
            assertThat(String(locked, Charsets.ISO_8859_1)).doesNotContain(PASSPHRASE)
            assertThat(String(locked, Charsets.UTF_16BE)).doesNotContain(PASSPHRASE)
        }

    @Test
    fun `a wrong passphrase does not open what the kept key sealed`() =
        runBlocking {
            encryption.turnOn(PASSPHRASE.toCharArray())
            val sealed = sealWithKept(PAYLOAD)

            val refused = runCatching { openWith("not the passphrase", sealed) }.exceptionOrNull()
            assertThat((refused as SealedBackupException).reason).isEqualTo(SealedBackupException.Reason.WRONG_OR_DAMAGED)
        }

    @Test
    fun `turning it on again with a new passphrase replaces the key`() =
        runBlocking {
            encryption.turnOn(PASSPHRASE.toCharArray())
            encryption.turnOn(NEW_PASSPHRASE.toCharArray())
            val sealed = sealWithKept(PAYLOAD)

            assertThat(openWith(NEW_PASSPHRASE, sealed)).isEqualTo(PAYLOAD)
            assertThat(runCatching { openWith(PASSPHRASE, sealed) }.isFailure).isTrue()
        }

    @Test
    fun `turning it off forgets the key`() =
        runBlocking {
            encryption.turnOn(PASSPHRASE.toCharArray())
            encryption.turnOff()

            assertThat(store.data.first().asMap()).isEmpty()
            assertThat(encryption.kept()).isEqualTo(KeptBackupKey.Off)
            assertThat(encryption.status.first()).isEqualTo(BackupEncryption.Status.OFF)
        }

    @Test
    fun `a key this phone can no longer open is lost, not off, so nothing goes out plain`() =
        runBlocking {
            encryption.turnOn(PASSPHRASE.toCharArray())
            lock.opens = false

            assertThat(encryption.kept()).isEqualTo(KeptBackupKey.Lost)
            assertThat(encryption.status.first()).isEqualTo(BackupEncryption.Status.NEEDS_PASSPHRASE)
        }

    @Test
    fun `a damaged or newer kept key reads as lost`() {
        val good = BackupEncryption.encode(ByteArray(BackupSeal.KEY_BYTES) { 7 }, ByteArray(BackupSeal.SALT_BYTES) { 3 }, cheap)
        assertThat(BackupEncryption.decode(good.copyOf())).isNotNull()

        assertThat(BackupEncryption.decode(good.copyOf(good.size - 1))).isNull()
        assertThat(BackupEncryption.decode(good.copyOf().apply { this[0] = 2 })).isNull()
        // A cost outside what the reader runs: one lane too many.
        assertThat(BackupEncryption.decode(good.copyOf().apply { this[6] = (BackupSeal.Kdf.MAX_LANES + 1).toByte() })).isNull()
    }

    @Test
    fun `the kept key holds the cost, salt and key it was given`() {
        val key = ByteArray(BackupSeal.KEY_BYTES) { (it * 3).toByte() }
        val salt = ByteArray(BackupSeal.SALT_BYTES) { (it + 40).toByte() }
        val decoded = BackupEncryption.decode(BackupEncryption.encode(key, salt, BackupSeal.Kdf.DEFAULT))!!

        assertThat(decoded.key).isEqualTo(key)
        assertThat(decoded.salt).isEqualTo(salt)
        assertThat(decoded.kdf).isEqualTo(BackupSeal.Kdf.DEFAULT)
    }

    private suspend fun sealWithKept(plain: ByteArray): ByteArray {
        val ready = encryption.kept() as KeptBackupKey.Ready
        val out = ByteArrayOutputStream()
        try {
            BackupSeal.sealing(out, ready.key.key, ready.key.salt, ready.key.kdf).use { it.write(plain) }
        } finally {
            ready.key.wipe()
        }
        assertThat(ready.key.key.all { it == 0.toByte() }).isTrue()
        return out.toByteArray()
    }

    /** What another phone does: nothing but the passphrase and the file. */
    private fun openWith(
        passphrase: String,
        sealed: ByteArray,
    ): ByteArray {
        val input = ByteArrayInputStream(sealed)
        val header = BackupSeal.readHeader(input)
        val key = BackupSeal.deriveKey(passphrase.toCharArray(), header.salt, header.kdf)
        return BackupSeal.opening(input, header, key).use { it.readBytes() }
    }

    /** Stands in for the Keystore: a reversible scramble, which can be told to stop opening. */
    private class StandInLock : BackupKeyLock {
        var opens = true
        val lockedBytes = mutableListOf<ByteArray>()

        override fun lock(plain: ByteArray): String {
            lockedBytes += plain.copyOf()
            return PREFIX + Base64.getEncoder().encodeToString(scramble(plain))
        }

        override fun unlock(stored: String): ByteArray? =
            if (!opens || !stored.startsWith(PREFIX)) null else scramble(Base64.getDecoder().decode(stored.removePrefix(PREFIX)))

        private fun scramble(bytes: ByteArray) = ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5A).toByte() }

        companion object {
            const val PREFIX = "standin:"
        }
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery staple"
        const val NEW_PASSPHRASE = "a different passphrase entirely"
        val PAYLOAD = "a full backup, sealed".toByteArray()
    }
}
