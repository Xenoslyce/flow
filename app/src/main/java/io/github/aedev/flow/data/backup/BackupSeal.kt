package io.github.aedev.flow.data.backup

import io.github.aedev.flow.sync.crypto.SyncCrypto
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.GeneralSecurityException

/** A sealed backup that would not open, and [reason] why, for the screen to say in the viewer's language. */
class SealedBackupException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    enum class Reason {
        /** A tag didn't verify: the wrong passphrase, or a changed, reordered or spliced file. GCM can't tell which. */
        WRONG_OR_DAMAGED,
        CUT_SHORT,
        NOT_SEALED,
        NEWER,

        /** The header asks for a key cost outside the bounds this app runs. */
        KEY_COST,
    }
}

/**
 * The envelope around a sealed backup (docs/ultra/encrypted-backups.md). It wraps any backup file byte for byte,
 * so the zip and JSON layouts inside are untouched, and a file without [MAGIC] is a plain backup as before.
 *
 * The key comes from the passphrase through Argon2id; the passphrase itself is never kept. The plaintext goes out
 * in [CHUNK] pieces, each sealed with AES-256-GCM under a nonce of the file's random prefix, the chunk's number and
 * a last-chunk flag, with the whole header as additional data. So a file that is cut short, reordered or spliced
 * from two backups fails to open instead of restoring part of one, and a large backup never sits whole in memory.
 */
object BackupSeal {
    const val CHUNK = 64 * 1024

    /** How many bytes [isSealed] looks at; give its PushbackInputStream at least this much room. */
    const val SNIFF_BYTES = 8
    private const val KDF_ARGON2ID: Byte = 1
    internal const val SALT_BYTES = 16
    private const val PREFIX_BYTES = 7
    internal const val KEY_BYTES = 32
    private val MAGIC = "FLOWENC".toByteArray(Charsets.US_ASCII) + byteArrayOf(1)

    init {
        check(MAGIC.size == SNIFF_BYTES)
    }

    private val HEADER_BYTES = MAGIC.size + 1 + 4 + 1 + 1 + SALT_BYTES + PREFIX_BYTES

    /** Argon2id cost. The header carries it, so [readHeader] only accepts costs inside these bounds (a file must not pick them). */
    data class Kdf(
        val memoryKib: Int,
        val passes: Int,
        val lanes: Int,
    ) {
        init {
            require(memoryKib in MIN_MEMORY_KIB..MAX_MEMORY_KIB) { "memory out of range" }
            require(passes in 1..MAX_PASSES) { "passes out of range" }
            require(lanes in 1..MAX_LANES) { "lanes out of range" }
        }

        companion object {
            const val MIN_MEMORY_KIB = 8 * 1024
            const val MAX_MEMORY_KIB = 256 * 1024
            const val MAX_PASSES = 10
            const val MAX_LANES = 4

            /** What a new sealed backup uses: 64 MiB, three passes, one lane. */
            val DEFAULT = Kdf(memoryKib = 64 * 1024, passes = 3, lanes = 1)
        }
    }

    /** What the first bytes of a sealed backup say: how its key was derived, and the nonce prefix of its chunks. */
    class Header internal constructor(
        val kdf: Kdf,
        val salt: ByteArray,
        internal val prefix: ByteArray,
    ) {
        internal val bytes: ByteArray =
            ByteBuffer
                .allocate(HEADER_BYTES)
                .put(MAGIC)
                .put(KDF_ARGON2ID)
                .putInt(kdf.memoryKib)
                .put(kdf.passes.toByte())
                .put(kdf.lanes.toByte())
                .put(salt)
                .put(prefix)
                .array()
    }

    fun newSalt(): ByteArray = SyncCrypto.randomBytes(SALT_BYTES)

    /** The 32-byte key for [passphrase] and [salt]. Slow on purpose; call it off the main thread. */
    fun deriveKey(
        passphrase: CharArray,
        salt: ByteArray,
        kdf: Kdf = Kdf.DEFAULT,
    ): ByteArray {
        require(salt.size == SALT_BYTES) { "salt must be $SALT_BYTES bytes" }
        val params =
            Argon2Parameters
                .Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(kdf.memoryKib)
                .withIterations(kdf.passes)
                .withParallelism(kdf.lanes)
                .withSalt(salt)
                .build()
        val encoded = Charsets.UTF_8.encode(CharBuffer.wrap(passphrase))
        val password = ByteArray(encoded.remaining()).also { encoded.get(it) }
        encoded.array().fill(0)
        return try {
            ByteArray(KEY_BYTES).also { out ->
                Argon2BytesGenerator().apply { init(params) }.generateBytes(password, out)
            }
        } catch (e: OutOfMemoryError) {
            // A phone with less memory free than the backup's key setting asks for fails to open it, not the app.
            throw IllegalStateException("Not enough memory to open this backup (${kdf.memoryKib} KiB)", e)
        } finally {
            password.fill(0)
        }
    }

    /**
     * True when [input] starts with a sealed backup's magic. Reads nothing past it: the bytes go back, so [input]
     * needs a pushback buffer of at least [SNIFF_BYTES].
     */
    fun isSealed(input: PushbackInputStream): Boolean {
        val head = ByteArray(MAGIC.size)
        val read = input.readNBytesCompat(head)
        if (read > 0) input.unread(head, 0, read)
        return read == MAGIC.size && head.contentEquals(MAGIC)
    }

    /** A stream that seals everything written to it into [out] under [key], which [salt] and [kdf] derived. */
    fun sealing(
        out: OutputStream,
        key: ByteArray,
        salt: ByteArray,
        kdf: Kdf = Kdf.DEFAULT,
    ): OutputStream {
        require(key.size == KEY_BYTES) { "key must be $KEY_BYTES bytes" }
        require(salt.size == SALT_BYTES) { "salt must be $SALT_BYTES bytes" }
        val header = Header(kdf, salt.copyOf(), SyncCrypto.randomBytes(PREFIX_BYTES))
        out.write(header.bytes)
        return SealingStream(out, key.copyOf(), header)
    }

    /** Reads a sealed backup's header from [input], which must be at its first byte. */
    fun readHeader(input: InputStream): Header {
        val bytes = ByteArray(HEADER_BYTES)
        if (input.readNBytesCompat(bytes) !=
            HEADER_BYTES
        ) {
            throw SealedBackupException(SealedBackupException.Reason.CUT_SHORT, "The file is too short to be a sealed backup.")
        }
        val buffer = ByteBuffer.wrap(bytes)
        val magic = ByteArray(MAGIC.size).also { buffer.get(it) }
        if (!magic.contentEquals(MAGIC)) throw SealedBackupException(SealedBackupException.Reason.NOT_SEALED, "Not a sealed backup.")
        if (buffer.get() !=
            KDF_ARGON2ID
        ) {
            throw SealedBackupException(SealedBackupException.Reason.NEWER, "The backup was sealed by a newer app.")
        }
        val kdf =
            runCatching { Kdf(memoryKib = buffer.int, passes = buffer.get().toInt(), lanes = buffer.get().toInt()) }
                .getOrElse {
                    throw SealedBackupException(
                        SealedBackupException.Reason.KEY_COST,
                        "The backup asks for a key cost this app won't run.",
                        it,
                    )
                }
        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        val prefix = ByteArray(PREFIX_BYTES).also { buffer.get(it) }
        return Header(kdf, salt, prefix)
    }

    /** The plaintext of the sealed backup in [input], read after [readHeader] gave [header]. */
    fun opening(
        input: InputStream,
        header: Header,
        key: ByteArray,
    ): InputStream = OpeningStream(PushbackInputStream(input, 1), key.copyOf(), header)

    internal fun nonce(
        prefix: ByteArray,
        index: Long,
        last: Boolean,
    ): ByteArray {
        if (index > 0xFFFF_FFFFL) throw IOException("The backup is too large to seal.")
        return ByteBuffer
            .allocate(SyncCrypto.NONCE_LEN)
            .put(prefix)
            .putInt(index.toInt())
            .put((if (last) 1 else 0).toByte())
            .array()
    }

    private class SealingStream(
        out: OutputStream,
        private val key: ByteArray,
        private val header: Header,
    ) : FilterOutputStream(out) {
        private val pending = ByteArrayOutputStream(CHUNK)
        private var index = 0L
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            if (closed) throw IOException("closed")
            var from = off
            val end = off + len
            while (from < end) {
                // A full chunk goes out only once more follows it, so the last chunk is always the one sealed on close.
                if (pending.size() == CHUNK) flushChunk(last = false)
                val take = minOf(CHUNK - pending.size(), end - from)
                pending.write(b, from, take)
                from += take
            }
        }

        private fun flushChunk(last: Boolean) {
            val sealed = SyncCrypto.seal(key, nonce(header.prefix, index, last), pending.toByteArray(), header.bytes)
            out.write(sealed)
            pending.reset()
            index++
        }

        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            try {
                flushChunk(last = true)
                out.flush()
            } finally {
                key.fill(0)
                out.close()
            }
        }
    }

    private class OpeningStream(
        private val input: PushbackInputStream,
        private val key: ByteArray,
        private val header: Header,
    ) : InputStream() {
        private var plain = ByteArray(0)
        private var at = 0
        private var index = 0L
        private var finished = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xFF
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (len == 0) return 0
            while (at == plain.size) {
                if (finished) return -1
                nextChunk()
            }
            val n = minOf(len, plain.size - at)
            System.arraycopy(plain, at, b, off, n)
            at += n
            return n
        }

        private fun nextChunk() {
            val sealed = ByteArray(CHUNK + SyncCrypto.TAG_LEN)
            val got = input.readNBytesCompat(sealed)
            if (got <
                SyncCrypto.TAG_LEN
            ) {
                throw SealedBackupException(SealedBackupException.Reason.CUT_SHORT, "The sealed backup is cut short.")
            }
            val next = input.read()
            val last = next == -1
            if (!last) input.unread(next)
            plain =
                try {
                    SyncCrypto.open(key, nonce(header.prefix, index, last), sealed.copyOf(got), header.bytes)
                } catch (e: GeneralSecurityException) {
                    throw SealedBackupException(
                        SealedBackupException.Reason.WRONG_OR_DAMAGED,
                        "Wrong passphrase, or the backup is damaged.",
                        e,
                    )
                }
            at = 0
            index++
            if (last) {
                finished = true
                key.fill(0)
            }
        }

        override fun close() {
            key.fill(0)
            input.close()
        }
    }
}

/** Reads until [into] is full or the stream ends; the count read. (InputStream.readNBytes needs API 33.) */
private fun InputStream.readNBytesCompat(into: ByteArray): Int {
    var total = 0
    while (total < into.size) {
        val n = read(into, total, into.size - total)
        if (n == -1) break
        total += n
    }
    return total
}
