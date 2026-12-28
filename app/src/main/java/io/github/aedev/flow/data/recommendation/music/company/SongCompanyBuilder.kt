package io.github.aedev.flow.data.recommendation.music.company

import io.github.aedev.flow.data.recommendation.music.MusicBrainParams

/**
 * Fork (Dec 27): builds [SongCompany] from every listen, oldest first. A sitting ends at a gap longer than the music
 * brain's session gap. Within one, two songs keep company once however often they meet within [SongCompany.WINDOW]
 * places, and a sitting longer than [SongCompany.LONG_SITTING] counts for less. Built with primitive arrays, as a
 * listening history runs to hundreds of thousands of plays.
 */
internal class SongCompanyBuilder(
    private val gapMs: Long = MusicBrainParams.SESSION_GAP_MS,
) {
    private val rows = HashMap<Long, Int>()
    private val names = ArrayList<String>()
    private val ids = ArrayList<String?>()
    private var keys = LongArray(CHUNK)
    private var sittingStart = IntArray(CHUNK).also { it[0] = 0 }
    private var sittingSongs = IntArray(CHUNK)
    private var sittingCount = 0
    private var songCount = 0
    private var placed = 0
    private var lastAt = Long.MIN_VALUE
    private var lastSong = -1

    /**
     * One listen, oldest first, with the song as this listen names it: the newest spelling wins, and a YouTube id once
     * known stays when a later listen has none.
     */
    fun add(
        key: Long,
        atMs: Long,
        artist: String = "",
        title: String = "",
        videoId: String? = null,
    ) {
        val song =
            rows.getOrPut(key) {
                if (songCount == keys.size) keys = keys.copyOf(songCount * 2)
                keys[songCount] = key
                names += ""
                ids += null
                songCount++
                songCount - 1
            }
        if (videoId != null) ids[song] = videoId
        if (artist.isNotEmpty() && title.isNotEmpty()) names[song] = SongCompany.nameOf(artist, title, ids[song])
        if (lastAt == Long.MIN_VALUE || atMs - lastAt > gapMs) close()
        lastAt = atMs
        if (song == lastSong) return
        lastSong = song
        if (placed == sittingSongs.size) sittingSongs = sittingSongs.copyOf(placed * 2)
        sittingSongs[placed++] = song
    }

    /** Ends the sitting under way; one of a single song is dropped, as it keeps no company. */
    private fun close() {
        val start = sittingStart[sittingCount]
        if (placed - start < 2) {
            placed = start
        } else {
            sittingCount++
            if (sittingCount + 1 >= sittingStart.size) sittingStart = sittingStart.copyOf(sittingStart.size * 2)
            sittingStart[sittingCount] = placed
        }
        lastSong = -1
    }

    fun build(): SongCompany {
        close()
        val starts = sittingStart.copyOf(sittingCount + 1)
        val songs = sittingSongs.copyOf(placed)
        val alone = DoubleArray(songCount)
        val pairs = PairCounts(minOf(MAX_START_PAIRS, maxOf(MIN_PAIRS, placed * SongCompany.WINDOW)))
        val seen = PairCounts(PER_SITTING)
        for (sitting in 0 until sittingCount) {
            val from = starts[sitting]
            val until = starts[sitting + 1]
            val length = until - from
            val weight = if (length > SongCompany.LONG_SITTING) SongCompany.LONG_SITTING.toDouble() / length else 1.0
            seen.clear()
            for (at in from until until) {
                val song = songs[at]
                if (seen.add(song.toLong() or SELF, 1f)) alone[song] += weight
                for (next in at + 1 until minOf(until, at + 1 + SongCompany.WINDOW)) {
                    val other = songs[next]
                    if (other == song) continue
                    val pair = pairKey(song, other)
                    if (seen.add(pair, 1f)) pairs.add(pair, weight.toFloat())
                }
            }
        }
        return neighbours(pairs, alone, starts, songs)
    }

    private fun neighbours(
        pairs: PairCounts,
        alone: DoubleArray,
        starts: IntArray,
        songs: IntArray,
    ): SongCompany {
        val counts = IntArray(songCount)
        pairs.forEach { pair, both ->
            if (both >= SongCompany.MIN_SITTINGS) {
                counts[(pair ushr SHIFT).toInt()]++
                counts[(pair and MASK).toInt()]++
            }
        }
        val start = IntArray(songCount + 1)
        for (song in 0 until songCount) start[song + 1] = start[song] + counts[song]
        val others = IntArray(start[songCount])
        val scored = FloatArray(start[songCount])
        val fill = start.copyOf(songCount)
        pairs.forEach { pair, both ->
            if (both >= SongCompany.MIN_SITTINGS) {
                val a = (pair ushr SHIFT).toInt()
                val b = (pair and MASK).toInt()
                val score = SongCompany.score(both.toDouble(), alone[a], alone[b]).toFloat()
                others[fill[a]] = b
                scored[fill[a]++] = score
                others[fill[b]] = a
                scored[fill[b]++] = score
            }
        }
        val keptStart = IntArray(songCount + 1)
        for (song in 0 until songCount) keptStart[song + 1] = keptStart[song] + minOf(counts[song], SongCompany.NEIGHBOURS)
        val keptOthers = IntArray(keptStart[songCount])
        val keptScores = FloatArray(keptStart[songCount])
        for (song in 0 until songCount) {
            (start[song] until start[song + 1])
                .sortedByDescending { scored[it] }
                .take(SongCompany.NEIGHBOURS)
                .forEachIndexed { at, from ->
                    keptOthers[keptStart[song] + at] = others[from]
                    keptScores[keptStart[song] + at] = scored[from]
                }
        }
        return SongCompany(keys.copyOf(songCount), keptStart, keptOthers, keptScores, starts, songs, names.toTypedArray())
    }

    private fun pairKey(
        a: Int,
        b: Int,
    ): Long = if (a < b) (a.toLong() shl SHIFT) or b.toLong() else (b.toLong() shl SHIFT) or a.toLong()

    /** Counts by a pair's key: an open-addressed table of primitives, so a few hundred thousand pairs stay small. */
    private class PairCounts(
        expected: Int,
    ) {
        private var slots = Integer.highestOneBit(maxOf(MIN_SLOTS, expected * LOAD_DIVISOR / LOAD_TIMES)) shl 1
        private var keys = LongArray(slots) { EMPTY }
        private var values = FloatArray(slots)
        private var size = 0

        /** Adds [amount] to [key]'s count; true when [key] was new. */
        fun add(
            key: Long,
            amount: Float,
        ): Boolean {
            if ((size + 1) * LOAD_DIVISOR > slots * LOAD_TIMES) grow()
            var at = slot(key)
            while (keys[at] != EMPTY && keys[at] != key) at = (at + 1) and (slots - 1)
            val fresh = keys[at] == EMPTY
            if (fresh) {
                keys[at] = key
                size++
            }
            values[at] += amount
            return fresh
        }

        fun clear() {
            if (size == 0) return
            keys.fill(EMPTY)
            values.fill(0f)
            size = 0
        }

        fun forEach(action: (Long, Float) -> Unit) {
            for (at in 0 until slots) if (keys[at] != EMPTY) action(keys[at], values[at])
        }

        private fun slot(key: Long): Int {
            var h = key * MIX
            h = h xor (h ushr HASH_SHIFT)
            return h.toInt() and (slots - 1)
        }

        private fun grow() {
            val oldKeys = keys
            val oldValues = values
            slots = slots shl 1
            keys = LongArray(slots) { EMPTY }
            values = FloatArray(slots)
            size = 0
            for (at in oldKeys.indices) if (oldKeys[at] != EMPTY) add(oldKeys[at], oldValues[at])
        }

        private companion object {
            const val EMPTY = -1L
            const val MIN_SLOTS = 16
            const val MIX = -0x61c8864680b583ebL
            const val HASH_SHIFT = 31

            // Grows past seven tenths full.
            const val LOAD_TIMES = 7
            const val LOAD_DIVISOR = 10
        }
    }

    private companion object {
        const val CHUNK = 4_096
        const val SHIFT = 32
        const val MASK = 0xFFFF_FFFFL

        /** Marks a song's own entry in a sitting's seen set, apart from any pair. */
        const val SELF = 1L shl 62
        const val MIN_PAIRS = 1_024
        const val MAX_START_PAIRS = 1 shl 18
        const val PER_SITTING = 256
    }
}
