package io.github.aedev.flow.data.recommendation.music.mood

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/**
 * Fork (Milestone 2): what the mood model heard in each song, by history key hash: the scores of [CLASSES], kept as
 * one byte each. A few hundred songs take a few kilobytes.
 */
internal class MoodProfiles {
    private val byKey = HashMap<Long, ByteArray>()
    private var mean: FloatArray? = null

    val size: Int get() = synchronized(byKey) { byKey.size }

    fun contains(key: Long): Boolean = synchronized(byKey) { key in byKey }

    fun put(
        key: Long,
        scores: FloatArray,
    ) = synchronized(byKey) {
        byKey[key] = ByteArray(CLASSES.size) { (scores[it].coerceIn(0f, 1f) * MAX).toInt().toByte() }
        mean = null
    }

    fun of(key: Long): FloatArray? = synchronized(byKey) { byKey[key]?.let(::decode) }

    /**
     * How alike two songs sound, 0..1: the cosine of their scores once the library's average is taken off, so what
     * nearly every song shares (it's music, it's pop) doesn't make everything look alike. 0 when either is unheard.
     */
    fun alike(
        a: Long,
        b: Long,
    ): Double {
        val (x, y, center) =
            synchronized(byKey) {
                val x = byKey[a] ?: return 0.0
                val y = byKey[b] ?: return 0.0
                Triple(decode(x), decode(y), mean ?: average().also { mean = it })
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

    /** The mood among [MOODS] this song scored highest on, when it scored at least [MOOD_FLOOR]; else null. */
    fun mood(key: Long): Int? {
        val scores = of(key) ?: return null
        val best = MOODS.maxBy { scores[CLASSES.indexOf(it)] }
        return best.takeIf { scores[CLASSES.indexOf(it)] >= MOOD_FLOOR }
    }

    /**
     * Fork: [key]'s strongest music classes (no speech, mood or the catch-all "Song"), strongest first: each at least
     * [SOUND_FLOOR] and a [SOUND_SHARE] of the strongest, since the model's genre scores run low on most songs.
     */
    fun sounds(
        key: Long,
        limit: Int,
    ): List<Int> {
        val scores = of(key) ?: return emptyList()
        val genres = CLASSES.indices.filter { CLASSES[it] in GENRES }
        val top = genres.maxOfOrNull { scores[it] } ?: return emptyList()
        return genres
            .filter { scores[it] >= maxOf(SOUND_FLOOR, top * SOUND_SHARE) }
            .sortedByDescending { scores[it] }
            .take(limit)
            .map { CLASSES[it] }
    }

    /** Fork: the mood [key] leans toward most and its score, when it reaches [LEAN_FLOOR]; for the song's About section. */
    fun leaning(key: Long): Pair<Int, Float>? {
        val scores = of(key) ?: return null
        val best = MOODS.maxBy { scores[CLASSES.indexOf(it)] }
        val score = scores[CLASSES.indexOf(best)]
        return (best to score).takeIf { score >= LEAN_FLOOR }
    }

    /** Fork: [keys]' scores with the library's average taken off and scaled to length one, for many comparisons at once. */
    fun centered(keys: Collection<Long>): Map<Long, FloatArray> {
        val (vectors, center) =
            synchronized(byKey) {
                keys.mapNotNull { key -> byKey[key]?.let { key to decode(it) } } to (mean ?: average().also { mean = it })
            }
        return vectors.associate { (key, v) -> key to unitAfter(v, center) }
    }

    private fun average(): FloatArray {
        val sum = FloatArray(CLASSES.size)
        for (bytes in byKey.values) for (i in sum.indices) sum[i] += (bytes[i].toInt() and BYTE) / MAX
        if (byKey.isNotEmpty()) for (i in sum.indices) sum[i] /= byKey.size
        return sum
    }

    fun write(file: File) {
        val copy = synchronized(byKey) { byKey.entries.map { it.key to it.value } }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(CLASSES.size)
            out.writeInt(copy.size)
            for ((key, bytes) in copy) {
                out.writeLong(key)
                out.write(bytes)
            }
        }
        if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}")
    }

    fun read(file: File) {
        if (!file.exists()) return
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC || input.readInt() != CLASSES.size) return
            val count = input.readInt()
            synchronized(byKey) {
                repeat(count) { byKey[input.readLong()] = ByteArray(CLASSES.size).also(input::readFully) }
                mean = null
            }
        }
    }

    private fun decode(bytes: ByteArray) = FloatArray(bytes.size) { (bytes[it].toInt() and BYTE) / MAX }

    companion object {
        /** YAMNet's music genres and moods (211 Pop music to 276 Scary music) and speech (0), for spoken tracks. */
        val CLASSES = intArrayOf(0) + (211..276).toList().toIntArray()

        /** Happy, sad, tender, exciting, angry and scary music. */
        val MOODS = (271..276).toList()
        const val MOOD_FLOOR = 0.2f

        /** Fork: YAMNet's music genres (211 Pop music to 270 Wedding music) without 261, "Song", which every song is. */
        val GENRES = (211..270).filter { it != SONG }.toSet()
        const val SOUND_FLOOR = 0.03f
        const val SOUND_SHARE = 0.25f
        const val LEAN_FLOOR = 0.03f
        private const val SONG = 261
        private const val MAGIC = 0x4D4F4F31
        private const val MAX = 255f
        private const val BYTE = 0xFF
    }
}
