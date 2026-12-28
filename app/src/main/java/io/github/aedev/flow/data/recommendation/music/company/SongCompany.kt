package io.github.aedev.flow.data.recommendation.music.company

import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Fork (Dec 27): which songs keep company in the owner's sittings, read from every listen in the ledger with the Last.fm
 * years in it. The music brain keeps only its 1,500 strongest song pairs and the Last.fm import leaves its pairs behind,
 * so radio could not use the owner's history to say what goes together. This keeps, for every song, the songs played
 * within [WINDOW] places of it in the same sitting, scored by how many sittings hold both against how many hold each
 * ([score]), so a song played with everything is no one's close neighbour. The sittings themselves are kept too, so a
 * radio can find old sittings that look like the one playing ([recall]).
 */
internal class SongCompany(
    /** Each song's key hash ([io.github.aedev.flow.data.scrobble.history.HistoryKeys]), by row. */
    val keys: LongArray,
    private val neighbourStart: IntArray,
    private val neighbours: IntArray,
    private val scores: FloatArray,
    private val sittingStart: IntArray,
    private val sittingSongs: IntArray,
    /** Each song as the ledger last named it, "artist", "title" and any YouTube id, by row. */
    private val names: Array<String> = Array(keys.size) { "" },
) {
    // Not apply: inside it, keys would be the map's own (empty) key set, and every lookup would miss.
    private val rows = HashMap<Long, Int>(keys.size * 2).also { map -> keys.forEachIndexed { row, key -> map[key] = row } }

    /** Each song's sittings, built once on first [recall]. */
    private val sittingsOf: Array<IntArray> by lazy {
        val counts = IntArray(keys.size)
        sittingSongs.forEach { counts[it]++ }
        val out = Array(keys.size) { IntArray(counts[it]) }
        val fill = IntArray(keys.size)
        for (sitting in 0 until sittingStart.size - 1) {
            for (at in sittingStart[sitting] until sittingStart[sitting + 1]) {
                val song = sittingSongs[at]
                out[song][fill[song]++] = sitting
            }
        }
        out
    }

    val songs: Int get() = keys.size

    /** [key]'s artist, title and YouTube id as the ledger last named them; null for a song it never had or never named. */
    fun name(key: Long): Triple<String, String, String?>? {
        val parts = names[rows[key] ?: return null].split(SEPARATOR)
        if (parts.size != NAME_PARTS || parts[0].isEmpty() || parts[1].isEmpty()) return null
        return Triple(parts[0], parts[1], parts[2].ifEmpty { null })
    }

    val sittings: Int get() = sittingStart.size - 1

    /** The songs that keep [key] company, closest first, with their scores; empty for a song the ledger never had. */
    fun neighbours(key: Long): List<Pair<Long, Float>> {
        val row = rows[key] ?: return emptyList()
        return (neighbourStart[row] until neighbourStart[row + 1]).map { keys[neighbours[it]] to scores[it] }
    }

    /**
     * Old sittings that look like [context] (key hashes; the first is the radio's own seed and counts double), and the
     * songs in them that [context] doesn't hold, likeliest first, at most [limit]. A song every sitting holds says little,
     * so each match counts by how rare the song is; a sitting that shares two or more songs with [context] counts more,
     * and a very long sitting less.
     */
    fun recall(
        context: LongArray,
        limit: Int,
    ): List<Pair<Long, Float>> {
        val known = context.toList().mapNotNull { rows[it] }
        if (known.isEmpty() || limit <= 0) return emptyList()
        val total = sittings.toDouble()
        val rarity = { song: Int -> ln(1.0 + total / maxOf(1, sittingsOf[song].size)) }
        val matched = HashMap<Int, Double>()
        val shared = HashMap<Int, Int>()
        known.distinct().forEachIndexed { at, song ->
            val weight = rarity(song) * if (song == rows[context.first()] && at == 0) SEED_WEIGHT else 1.0
            sittingsOf[song].forEach { sitting ->
                matched[sitting] = (matched[sitting] ?: 0.0) + weight
                shared[sitting] = (shared[sitting] ?: 0) + 1
            }
        }
        val best =
            matched.entries
                .map { (sitting, score) ->
                    val length = sittingStart[sitting + 1] - sittingStart[sitting]
                    val breadth = if (length > LONG_SITTING) sqrt(length.toDouble() / LONG_SITTING) else 1.0
                    val agreement = if ((shared[sitting] ?: 0) >= 2) AGREEMENT else 1.0
                    sitting to score * agreement / breadth
                }.sortedByDescending { it.second }
                .take(SITTINGS_READ)
        val skip = known.toHashSet()
        val candidates = HashMap<Int, Double>()
        best.forEach { (sitting, score) ->
            for (at in sittingStart[sitting] until sittingStart[sitting + 1]) {
                val song = sittingSongs[at]
                if (song !in skip) candidates[song] = (candidates[song] ?: 0.0) + score * rarity(song)
            }
        }
        val top = candidates.values.maxOrNull() ?: return emptyList()
        return candidates.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { keys[it.key] to (it.value / top).toFloat() }
    }

    fun write(out: DataOutputStream) {
        out.writeInt(MAGIC)
        writeLongs(out, keys)
        writeInts(out, neighbourStart)
        writeInts(out, neighbours)
        out.writeInt(scores.size)
        scores.forEach(out::writeFloat)
        writeInts(out, sittingStart)
        writeInts(out, sittingSongs)
        names.forEach(out::writeUTF)
    }

    companion object {
        /** How many places apart two plays of one sitting may be and still keep company. */
        const val WINDOW = 5

        /** The most neighbours kept for one song. */
        const val NEIGHBOURS = 64

        /** How many sittings must hold both songs before they count as company. */
        const val MIN_SITTINGS = 2

        /** Shrinks a pair seen in few sittings: two songs met twice are not yet inseparable. */
        const val SHRINK = 5.0

        /** A sitting longer than this counts less, as a day on shuffle says less about what goes together. */
        const val LONG_SITTING = 40

        private const val SEED_WEIGHT = 2.0
        private const val AGREEMENT = 1.5
        private const val SITTINGS_READ = 40
        private const val MAGIC = 0x53434F31
        private const val SEPARATOR = '\u0001'
        private const val NAME_PARTS = 3

        /**
         * How closely two songs keep company: the sittings holding both, [both], against those holding each ([a], [b]),
         * cosine-style, then shrunk while [both] is small.
         */
        fun score(
            both: Double,
            a: Double,
            b: Double,
        ): Double = if (a <= 0 || b <= 0) 0.0 else both / sqrt(a * b) * (both / (both + SHRINK))

        fun read(input: DataInputStream): SongCompany? {
            if (input.readInt() != MAGIC) return null
            val keys = readLongs(input)
            val neighbourStart = readInts(input)
            val neighbours = readInts(input)
            val scores = FloatArray(input.readInt()) { input.readFloat() }
            val sittingStart = readInts(input)
            val sittingSongs = readInts(input)
            return SongCompany(keys, neighbourStart, neighbours, scores, sittingStart, sittingSongs, Array(keys.size) { input.readUTF() })
        }

        /** A song's name as [names] keeps it. */
        fun nameOf(
            artist: String,
            title: String,
            videoId: String?,
        ): String = listOf(artist, title, videoId.orEmpty()).joinToString(SEPARATOR.toString())

        private fun writeLongs(
            out: DataOutputStream,
            values: LongArray,
        ) {
            out.writeInt(values.size)
            values.forEach(out::writeLong)
        }

        private fun writeInts(
            out: DataOutputStream,
            values: IntArray,
        ) {
            out.writeInt(values.size)
            values.forEach(out::writeInt)
        }

        private fun readLongs(input: DataInputStream): LongArray = LongArray(input.readInt()) { input.readLong() }

        private fun readInts(input: DataInputStream): IntArray = IntArray(input.readInt()) { input.readInt() }
    }
}
