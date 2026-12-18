package io.github.aedev.flow.data.scrobble.history

/**
 * The plays earlier imports taught the music engine, so picking the same export twice, or Last.fm after a
 * Takeout that held the same plays, teaches nothing twice. Each play is one number: the song's key hash
 * in the high bits and the two minutes it started in below them, kept sorted.
 */
internal class ListenFingerprints(
    val prints: LongArray = LongArray(0),
    /** An engine with fewer plays than this was reset or restored since, so these plays are gone from it. */
    val importedPlays: Int = 0,
) {
    val size: Int get() = prints.size

    fun contains(
        trackKey: String,
        atMs: Long,
    ): Boolean {
        val bucket = bucketOf(atMs)
        val high = hashBits(trackKey)
        return (bucket - 1..bucket + 1).any { it >= 0 && prints.binarySearch(high or it) >= 0 }
    }

    /** Whether one packed print (see [Companion.of]) is already known; used by import recovery. */
    fun containsHash(print: Long): Boolean = prints.binarySearch(print) >= 0

    fun plus(
        keys: List<String>,
        listens: List<ImportedListen>,
    ): ListenFingerprints {
        val added = LongArray(keys.size) { of(keys[it], listens[it].atMs) }
        return ListenFingerprints(merged(prints, added), importedPlays + keys.size)
    }

    companion object {
        const val MAX_PRINTS = 4_000_000
        private const val BUCKET_MS = 120_000L
        private const val BUCKET_BITS = 26
        private const val BUCKET_MASK = (1L shl BUCKET_BITS) - 1

        fun of(
            trackKey: String,
            atMs: Long,
        ): Long = hashBits(trackKey) or bucketOf(atMs)

        // Shifted past the sign bit, so the array sorts by song first.
        private fun hashBits(trackKey: String): Long = (HistoryKeys.hash(trackKey) ushr (BUCKET_BITS + 1)) shl BUCKET_BITS

        private fun bucketOf(atMs: Long): Long = (atMs.coerceAtLeast(0L) / BUCKET_MS) and BUCKET_MASK

        /** [a] sorted and unique; so is the result. */
        internal fun merged(
            a: LongArray,
            b: LongArray,
        ): LongArray {
            val add = b.copyOf().also { it.sort() }
            val out = LongArray(a.size + add.size)
            var i = 0
            var j = 0
            var n = 0
            while (i < a.size || j < add.size) {
                val next =
                    when {
                        j >= add.size -> a[i++]
                        i >= a.size -> add[j++]
                        a[i] <= add[j] -> a[i++]
                        else -> add[j++]
                    }
                if (n == 0 || out[n - 1] != next) out[n++] = next
            }
            return out.copyOf(n)
        }
    }
}
