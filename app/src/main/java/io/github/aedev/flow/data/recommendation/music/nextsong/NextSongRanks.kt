package io.github.aedev.flow.data.recommendation.music.nextsong

/**
 * Where the real next song lands for one replayed play, first by "what came right after this song" alone and then by the
 * stronger of that and the model, the way radio will combine them. Ties go to the song played more often, and the song
 * that just played is never a candidate.
 */
internal class NextSongRanks(
    private val vocab: NextSongVocab,
    private val pop: Map<Long, Int>,
) {
    private val popOfRow = IntArray(vocab.songs) { if (it == NextSongNet.UNKNOWN) -1 else pop[vocab.keyOf(it)] ?: 0 }
    private val sortedPop = pop.values.toIntArray().apply { sort() }
    private val boost = DoubleArray(vocab.songs)
    private val boosted = ArrayList<Int>()
    private var anchor = 0L
    private var target = 0L
    private var after: Map<Long, Int> = emptyMap()
    private var popTarget = -1
    private var transTarget = 0.0
    private var rowTarget = 0
    private var rowAnchor = 0

    fun aim(
        anchor: Long,
        target: Long,
        after: Map<Long, Int>,
    ) {
        for (row in boosted) boost[row] = 0.0
        boosted.clear()
        this.anchor = anchor
        this.target = target
        this.after = after
        popTarget = pop[target] ?: -1
        transTarget = after[target]?.let { squash(it.toDouble()) } ?: 0.0
        rowTarget = vocab.row(target)
        rowAnchor = vocab.row(anchor)
        for ((key, count) in after) {
            val row = vocab.row(key)
            if (row == NextSongNet.UNKNOWN) continue
            boost[row] = squash(count.toDouble())
            boosted += row
        }
    }

    fun transitionRank(): Int {
        if (popTarget < 0) return MISS
        var rank = 0
        for ((key, count) in after) {
            if (key == target) continue
            if (ahead(squash(count.toDouble()), transTarget, pop[key] ?: 0)) rank++
        }
        if (transTarget == 0.0) {
            var zeros = sortedPop.size - upperBound(popTarget)
            for (key in after.keys) if (key != target && (pop[key] ?: 0) > popTarget) zeros--
            if ((pop[anchor] ?: 0) > popTarget) zeros--
            rank += zeros
        }
        return rank
    }

    fun modelRank(
        chances: FloatArray,
        scale: Float,
    ): Int {
        val own = if (rowTarget != NextSongNet.UNKNOWN) squash(chances[rowTarget].toDouble() * scale) else 0.0
        val score = maxOf(transTarget, own)
        if (score == 0.0) return MISS
        var rank = 0
        for (row in 1 until vocab.songs) {
            if (row == rowTarget || row == rowAnchor) continue
            if (ahead(maxOf(boost[row], squash(chances[row].toDouble() * scale)), score, popOfRow[row])) {
                rank++
                if (rank >= NextSongTraining.TOP) return rank
            }
        }
        for ((key, count) in after) {
            if (key == target || vocab.row(key) != NextSongNet.UNKNOWN) continue
            if (ahead(squash(count.toDouble()), score, pop[key] ?: 0)) rank++
        }
        return rank
    }

    private fun ahead(
        score: Double,
        targetScore: Double,
        popularity: Int,
    ): Boolean = score > targetScore || (score == targetScore && popularity > popTarget)

    /** First index in [sortedPop] whose value is above [value]. */
    private fun upperBound(value: Int): Int {
        var lo = 0
        var hi = sortedPop.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sortedPop[mid] <= value) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        const val MISS = Int.MAX_VALUE

        /** Same curve as MusicBrainRanker.squash, so model and transition scores meet on one scale. */
        fun squash(x: Double): Double = x / (1 + x)
    }
}
