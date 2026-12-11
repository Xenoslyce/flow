package io.github.aedev.flow.data.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import kotlin.random.Random

class BackupSealTest {
    // The cheapest cost the reader accepts, so the tests stay quick; the app seals with Kdf.DEFAULT.
    private val kdf = BackupSeal.Kdf(memoryKib = BackupSeal.Kdf.MIN_MEMORY_KIB, passes = 1, lanes = 1)
    private val passphrase = "correct horse battery staple".toCharArray()
    private val salt = ByteArray(16) { it.toByte() }
    private val key = BackupSeal.deriveKey(passphrase, salt, kdf)
    private val tag = 16
    private val headerBytes = 38

    private fun seal(plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        BackupSeal.sealing(out, key, salt, kdf).use { it.write(plain) }
        return out.toByteArray()
    }

    private fun open(
        sealed: ByteArray,
        with: CharArray = passphrase,
    ): ByteArray {
        val input = ByteArrayInputStream(sealed)
        val header = BackupSeal.readHeader(input)
        val derived = BackupSeal.deriveKey(with, header.salt, header.kdf)
        return BackupSeal.opening(input, header, derived).use { it.readBytes() }
    }

    @Test
    fun `round trip at every chunk boundary`() {
        val chunk = BackupSeal.CHUNK
        for (size in listOf(0, 1, chunk - 1, chunk, chunk + 1, 2 * chunk, 5 * 1024 * 1024 + 17)) {
            val plain = Random(size).nextBytes(size)
            val sealed = seal(plain)
            val chunks = maxOf(1, (size + chunk - 1) / chunk)
            assertThat(sealed.size).isEqualTo(headerBytes + size + chunks * tag)
            assertThat(open(sealed)).isEqualTo(plain)
        }
    }

    @Test
    fun `small writes seal the same as one big write`() {
        val plain = Random(7).nextBytes(BackupSeal.CHUNK * 2 + 300)
        val out = ByteArrayOutputStream()
        BackupSeal.sealing(out, key, salt, kdf).use { stream ->
            plain.forEach { stream.write(it.toInt()) }
        }
        assertThat(open(out.toByteArray())).isEqualTo(plain)
    }

    @Test
    fun `a wrong passphrase does not open`() {
        val sealed = seal("hello".toByteArray())
        assertThrows(SealedBackupException::class.java) { open(sealed, "wrong".toCharArray()) }
    }

    @Test
    fun `a flipped byte does not open`() {
        val sealed = seal(Random(1).nextBytes(1000))
        sealed[headerBytes + 10] = (sealed[headerBytes + 10].toInt() xor 1).toByte()
        assertThrows(SealedBackupException::class.java) { open(sealed) }
    }

    @Test
    fun `a changed header does not open`() {
        val sealed = seal(Random(2).nextBytes(1000))
        // the last byte of the nonce prefix: the key still derives, the chunk no longer opens
        sealed[headerBytes - 1] = (sealed[headerBytes - 1].toInt() xor 1).toByte()
        assertThrows(SealedBackupException::class.java) { open(sealed) }
    }

    @Test
    fun `a backup cut after a whole chunk does not open`() {
        val sealed = seal(Random(3).nextBytes(BackupSeal.CHUNK * 2 + 5))
        val cut = sealed.copyOf(headerBytes + BackupSeal.CHUNK + tag)
        assertThrows(SealedBackupException::class.java) { open(cut) }
    }

    @Test
    fun `a backup cut inside a chunk does not open`() {
        val sealed = seal(Random(4).nextBytes(BackupSeal.CHUNK + 5))
        assertThrows(SealedBackupException::class.java) { open(sealed.copyOf(sealed.size - 3)) }
    }

    @Test
    fun `swapped chunks do not open`() {
        val chunk = BackupSeal.CHUNK + tag
        val sealed = seal(Random(5).nextBytes(BackupSeal.CHUNK * 3))
        val swapped = sealed.copyOf()
        System.arraycopy(sealed, headerBytes, swapped, headerBytes + chunk, chunk)
        System.arraycopy(sealed, headerBytes + chunk, swapped, headerBytes, chunk)
        assertThrows(SealedBackupException::class.java) { open(swapped) }
    }

    @Test
    fun `bytes added after the last chunk do not open`() {
        val sealed = seal(Random(6).nextBytes(100)) + byteArrayOf(0, 1, 2)
        assertThrows(SealedBackupException::class.java) { open(sealed) }
    }

    @Test
    fun `a header asking for a huge key cost is refused before any work`() {
        val sealed = seal("x".toByteArray())
        // memory field: right after the magic and the kdf byte
        ByteBuffer.wrap(sealed).putInt(9, 1 shl 30)
        assertThrows(SealedBackupException::class.java) { BackupSeal.readHeader(ByteArrayInputStream(sealed)) }
    }

    @Test
    fun `the same backup seals differently each time`() {
        val plain = "same".toByteArray()
        assertThat(seal(plain)).isNotEqualTo(seal(plain))
    }

    @Test
    fun `sniffing tells sealed from plain and leaves the stream as it was`() {
        val sealed = seal("hi".toByteArray())
        val sealedIn = PushbackInputStream(ByteArrayInputStream(sealed), 16)
        assertThat(BackupSeal.isSealed(sealedIn)).isTrue()
        assertThat(sealedIn.readBytes()).isEqualTo(sealed)

        val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "rest of a plain backup".toByteArray()
        val zipIn = PushbackInputStream(ByteArrayInputStream(zip), 16)
        assertThat(BackupSeal.isSealed(zipIn)).isFalse()
        assertThat(zipIn.readBytes()).isEqualTo(zip)

        val empty = PushbackInputStream(ByteArrayInputStream(ByteArray(0)), 16)
        assertThat(BackupSeal.isSealed(empty)).isFalse()
    }

    @Test
    fun `the key depends on the passphrase and the salt`() {
        val other = BackupSeal.deriveKey("another".toCharArray(), salt, kdf)
        val otherSalt = BackupSeal.deriveKey(passphrase, ByteArray(16) { 9 }, kdf)
        assertThat(key).hasLength(32)
        assertThat(other).isNotEqualTo(key)
        assertThat(otherSalt).isNotEqualTo(key)
        assertThat(BackupSeal.deriveKey(passphrase, salt, kdf)).isEqualTo(key)
    }
}
