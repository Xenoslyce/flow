package io.github.aedev.flow.data.recommendation.meaning

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sqrt

/** Fork: one song's lyrics vector, for comparing many songs at once. */
internal class MeaningVector(
    val videoId: String,
    val title: String,
    val artist: String,
    val vector: FloatArray,
)

/** A song the meaning model has read, and how close its lyrics are to a search. */
internal data class MeaningHit(
    val videoId: String,
    val title: String,
    val artist: String,
    val score: Double,
)

/**
 * Fork (Milestone 2): the meaning of each song's lyrics, by video id, with its title and artist so a search can show
 * it. A vector is kept as 256 signed bytes and one scale, about 300 bytes a song.
 */
internal class MeaningIndex(
    private val dim: Int,
) {
    private class Entry(
        val title: String,
        val artist: String,
        val scale: Float,
        val bytes: ByteArray,
    )

    private val entries = LinkedHashMap<String, Entry>()

    val size: Int get() = synchronized(entries) { entries.size }

    fun contains(videoId: String): Boolean = synchronized(entries) { videoId in entries }

    fun put(
        videoId: String,
        title: String,
        artist: String,
        vector: FloatArray,
    ) {
        val peak = vector.maxOf { abs(it) }.takeIf { it > 0f } ?: return
        val scale = peak / MAX
        val bytes = ByteArray(dim) { (vector[it] / scale).toInt().coerceIn(-MAX.toInt(), MAX.toInt()).toByte() }
        synchronized(entries) { entries[videoId] = Entry(title, artist, scale, bytes) }
    }

    /** The [limit] songs closest to [query] (length one), closest first, none under [floor]. */
    fun search(
        query: FloatArray,
        limit: Int,
        floor: Double,
    ): List<MeaningHit> {
        val snapshot = synchronized(entries) { entries.entries.map { it.key to it.value } }
        return snapshot
            .map { (id, entry) ->
                var dot = 0.0
                for (d in 0 until dim) dot += query[d] * entry.bytes[d] * entry.scale
                MeaningHit(id, entry.title, entry.artist, dot)
            }.filter { it.score >= floor }
            .sortedByDescending { it.score }
            .take(limit)
    }

    /**
     * Fork: the [limit] other songs whose lyrics read closest to [videoId]'s, closest first; empty when it isn't read.
     * Compared with the library's average taken off, so what nearly all lyrics share (love, night, baby) doesn't make
     * every song look alike.
     */
    fun near(
        videoId: String,
        limit: Int,
        floor: Double,
    ): List<MeaningHit> {
        val all = vectors(centred = true)
        val own = all.firstOrNull { it.videoId == videoId } ?: return emptyList()
        return all
            .asSequence()
            .filter { it.videoId != videoId }
            .map { MeaningHit(it.videoId, it.title, it.artist, dotOf(own.vector, it.vector)) }
            .filter { it.score >= floor }
            .sortedByDescending { it.score }
            .take(limit)
            .toList()
    }

    /** Fork: every song's lyrics vector at length one, with the library's average taken off first when [centred]. */
    fun vectors(centred: Boolean): List<MeaningVector> {
        val snapshot = synchronized(entries) { entries.entries.map { it.key to it.value } }
        val raw = snapshot.map { (id, entry) -> Triple(id, entry, FloatArray(dim) { entry.bytes[it] * entry.scale }) }
        val center = FloatArray(dim)
        if (centred && raw.isNotEmpty()) {
            for ((_, _, v) in raw) for (i in center.indices) center[i] += v[i] / raw.size
        }
        return raw.map { (id, entry, v) ->
            for (i in v.indices) v[i] -= center[i]
            val length = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
            if (length > 0f) for (i in v.indices) v[i] /= length
            MeaningVector(id, entry.title, entry.artist, v)
        }
    }

    private fun dotOf(
        a: FloatArray,
        b: FloatArray,
    ): Double {
        var sum = 0.0
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    fun write(file: File) {
        val copy = synchronized(entries) { entries.entries.map { it.key to it.value } }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(dim)
            out.writeInt(copy.size)
            for ((id, entry) in copy) {
                out.writeUTF(id)
                out.writeUTF(entry.title)
                out.writeUTF(entry.artist)
                out.writeFloat(entry.scale)
                out.write(entry.bytes)
            }
        }
        if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}")
    }

    fun read(file: File) {
        if (!file.exists()) return
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC || input.readInt() != dim) return
            val count = input.readInt()
            synchronized(entries) {
                repeat(count) {
                    val id = input.readUTF()
                    entries[id] = Entry(input.readUTF(), input.readUTF(), input.readFloat(), ByteArray(dim).also(input::readFully))
                }
            }
        }
    }

    private companion object {
        const val MAGIC = 0x4D4E4731
        const val MAX = 127f
    }
}
