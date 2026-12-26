package io.github.aedev.flow.data.recommendation.music.mood

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Fork (Milestone 2): each heard song's sound fingerprint. YAMNet's 1,024-number embedding, averaged over the seconds the
 * model heard, is folded to [DIM] numbers by a fixed random projection (which keeps how alike two songs are) and kept
 * as signed bytes with one scale, about 260 bytes a song. Two songs are compared after the library's average sound is
 * taken off, so what nearly every song shares doesn't make everything look alike.
 */
internal class SoundPrints {
    private class Print(
        val scale: Float,
        val bytes: ByteArray,
    ) {
        fun decode(): FloatArray = FloatArray(bytes.size) { bytes[it] * scale }
    }

    private val byKey = HashMap<Long, Print>()
    private var mean: FloatArray? = null

    val size: Int get() = synchronized(byKey) { byKey.size }

    fun contains(key: Long): Boolean = synchronized(byKey) { key in byKey }

    /** Keeps [embedding] (YAMNet's [MoodNet.EMBEDDING] numbers) as [key]'s fingerprint. */
    fun put(
        key: Long,
        embedding: FloatArray,
    ) {
        val folded = project(embedding)
        val peak = folded.maxOf { abs(it) }.takeIf { it > 0f } ?: return
        val scale = peak / MAX
        val bytes = ByteArray(DIM) { (folded[it] / scale).toInt().coerceIn(-MAX.toInt(), MAX.toInt()).toByte() }
        synchronized(byKey) {
            byKey[key] = Print(scale, bytes)
            mean = null
        }
    }

    /** How alike two songs sound, 0..1: the cosine of their centred fingerprints. Null when either has none. */
    fun alike(
        a: Long,
        b: Long,
    ): Double? {
        val (x, y, center) =
            synchronized(byKey) {
                val x = byKey[a] ?: return null
                val y = byKey[b] ?: return null
                Triple(x.decode(), y.decode(), mean ?: average().also { mean = it })
            }
        var dot = 0.0
        var xx = 0.0
        var yy = 0.0
        for (i in x.indices) {
            val p = x[i] - center[i]
            val q = y[i] - center[i]
            dot += p * q
            xx += p * p
            yy += q * q
        }
        if (xx == 0.0 || yy == 0.0) return 0.0
        return (dot / sqrt(xx * yy)).coerceAtLeast(0.0)
    }

    /** Fork: [keys]' fingerprints with the library's average taken off and scaled to length one, for many comparisons at once. */
    fun centered(keys: Collection<Long>): Map<Long, FloatArray> {
        val (vectors, center) =
            synchronized(byKey) {
                keys.mapNotNull { key -> byKey[key]?.let { key to it.decode() } } to (mean ?: average().also { mean = it })
            }
        return vectors.associate { (key, v) -> key to unitAfter(v, center) }
    }

    private fun average(): FloatArray {
        val sum = FloatArray(DIM)
        for (print in byKey.values) {
            val v = print.decode()
            for (i in sum.indices) sum[i] += v[i]
        }
        if (byKey.isNotEmpty()) for (i in sum.indices) sum[i] /= byKey.size
        return sum
    }

    fun write(file: File) {
        val copy = synchronized(byKey) { byKey.entries.map { it.key to it.value } }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(DIM)
            out.writeInt(copy.size)
            for ((key, print) in copy) {
                out.writeLong(key)
                out.writeFloat(print.scale)
                out.write(print.bytes)
            }
        }
        if (!temp.renameTo(file)) throw IOException("Sound prints not saved")
    }

    fun read(file: File) {
        if (!file.isFile) return
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC || input.readInt() != DIM) return
            val count = input.readInt()
            val read = HashMap<Long, Print>(count)
            repeat(count) {
                val key = input.readLong()
                val scale = input.readFloat()
                val bytes = ByteArray(DIM)
                input.readFully(bytes)
                read[key] = Print(scale, bytes)
            }
            synchronized(byKey) {
                byKey.putAll(read)
                mean = null
            }
        }
    }

    companion object {
        const val DIM = 256
        private const val MAGIC = 0x534E4431
        private const val MAX = 127f
        private const val SEED = 0x59414D4EL

        /** A fixed Gaussian projection from YAMNet's 1,024 numbers to [DIM]: the same on every phone and every run. */
        private val PROJECTION: FloatArray by lazy {
            val random = Random(SEED)
            val scale = (1.0 / sqrt(DIM.toDouble())).toFloat()
            FloatArray(DIM * MoodNet.EMBEDDING) { (random.nextGaussian() * scale).toFloat() }
        }

        internal fun project(embedding: FloatArray): FloatArray {
            val matrix = PROJECTION
            return FloatArray(DIM) { row ->
                var sum = 0f
                val at = row * MoodNet.EMBEDDING
                for (c in 0 until MoodNet.EMBEDDING) sum += matrix[at + c] * embedding[c]
                sum
            }
        }
    }
}

/** [v] minus [center], scaled to length one; all zeros when nothing is left. */
internal fun unitAfter(
    v: FloatArray,
    center: FloatArray,
): FloatArray {
    val out = FloatArray(v.size) { v[it] - center[it] }
    val length = sqrt(out.sumOf { (it * it).toDouble() }).toFloat()
    if (length > 0f) for (i in out.indices) out[i] /= length
    return out
}

/** The dot product of two equal-length vectors. */
internal fun dot(
    a: FloatArray,
    b: FloatArray,
): Double {
    var sum = 0.0
    for (i in a.indices) sum += a[i] * b[i]
    return sum
}
