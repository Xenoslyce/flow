package io.github.aedev.flow.data.recommendation.music.nextsong

/** Replays the later plays: where the real next song lands by transitions alone, and by the stronger of them and the model. */
internal class NextSongReplayRun(
    private val plays: NextSongPlays,
    private val vocab: NextSongVocab,
    private val ids: IntArray,
    private val by: IntArray,
    private val starts: IntArray,
    private val buckets: IntArray,
    private val cut: Int,
    private val config: NextSongConfig,
) {
    fun run(
        net: NextSongNet,
        keepGoing: () -> Boolean,
    ): NextSongReplay? {
        val keys = plays.keys
        val pop = HashMap<Long, Int>()
        val artistOf = HashMap<Long, Long>()
        for (t in 0 until cut) {
            pop.merge(keys[t], 1, Int::plus)
            artistOf[keys[t]] = plays.artists[t]
        }
        val next = HashMap<Long, HashMap<Long, Int>>()
        for (t in 1 until cut) if (plays.follows(t)) next.getOrPut(keys[t - 1]) { HashMap() }.merge(keys[t], 1, Int::plus)
        val ranks = NextSongRanks(vocab, pop, artistOf)
        val all = (cut until plays.size).filter { plays.follows(it) }
        val step = maxOf(1, all.size / config.maxTests)
        val tests = all.filterIndexed { i, _ -> i % step == 0 }
        val chances = FloatArray(vocab.songs.size)
        val byArtist = FloatArray(vocab.artists.size)
        val scales = NextSongTraining.SCALES
        val half = tests.size / 2
        val transitionHits = IntArray(2)
        val modelHits = Array(2) { IntArray(scales.size) }
        for ((i, t) in tests.withIndex()) {
            if (i % NextSongTraining.CHECK_EVERY == 0 && !keepGoing()) return null
            val part = if (i < half) 0 else 1
            ranks.aim(keys[t - 1], keys[t], plays.artists[t], next[keys[t - 1]].orEmpty())
            if (ranks.transitionRank() < NextSongTraining.TOP) transitionHits[part]++
            net.encode(ids, by, starts[t], t, buckets[t])
            net.chances(chances, byArtist)
            for (s in scales.indices) if (ranks.modelRank(chances, byArtist, scales[s]) < NextSongTraining.TOP) modelHits[part][s]++
        }
        val best = scales.indices.maxBy { modelHits[0][it] }
        return NextSongReplay(tests.size - half, transitionHits[1], modelHits[1][best], scales[best])
    }
}

/**
 * Where the real next song lands for one replayed play, first by "what came right after this song" alone and then by the
 * stronger of that and the model, the way radio combines them. Every song heard before the replay is a candidate, songs
 * the model has no row for scored through their artist. Ties go to the song played more often, and the song that just
 * played is never a candidate.
 */
internal class NextSongRanks(
    private val vocab: NextSongVocab,
    private val pop: Map<Long, Int>,
    private val artistOf: Map<Long, Long>,
) {
    private val songs = vocab.songs
    private val popOfRow = IntArray(songs.size) { if (it == NextSongNet.UNKNOWN) -1 else pop[songs.keyOf(it)] ?: 0 }
    private val sortedPop = pop.values.toIntArray().apply { sort() }
    private val unrowed: Array<IntArray>
    private val boost = DoubleArray(songs.size)
    private val boosted = ArrayList<Int>()
    private val afterUnrowed = HashMap<Int, Int>()
    private var anchor = 0L
    private var target = 0L
    private var after: Map<Long, Int> = emptyMap()
    private var popTarget = -1
    private var transTarget = 0.0
    private var rowTarget = 0
    private var artistTarget = 0
    private var rowAnchor = 0
    private var unrowedAnchorArtist = 0

    init {
        val lists = Array(vocab.artists.size) { ArrayList<Int>() }
        for ((key, p) in pop) {
            if (songs.row(key) != NextSongNet.UNKNOWN) continue
            val a = artistRow(key)
            if (a != NextSongNet.UNKNOWN) lists[a] += p
        }
        unrowed = Array(lists.size) { lists[it].sortedDescending().toIntArray() }
    }

    private fun artistRow(key: Long): Int = artistOf[key]?.let(vocab.artists::row) ?: NextSongNet.UNKNOWN

    fun aim(
        anchor: Long,
        target: Long,
        targetArtist: Long,
        after: Map<Long, Int>,
    ) {
        for (row in boosted) boost[row] = 0.0
        boosted.clear()
        afterUnrowed.clear()
        this.anchor = anchor
        this.target = target
        this.after = after
        popTarget = pop[target] ?: -1
        transTarget = after[target]?.let { squash(it.toDouble()) } ?: 0.0
        rowTarget = songs.row(target)
        artistTarget = vocab.artists.row(targetArtist)
        rowAnchor = songs.row(anchor)
        unrowedAnchorArtist = if (rowAnchor == NextSongNet.UNKNOWN && pop.containsKey(anchor)) artistRow(anchor) else 0
        for ((key, count) in after) {
            val row = songs.row(key)
            if (row != NextSongNet.UNKNOWN) {
                boost[row] = squash(count.toDouble())
                boosted += row
            } else if (key != target) {
                afterUnrowed.merge(artistRow(key), 1, Int::plus)
            }
        }
    }

    fun transitionRank(): Int {
        if (popTarget < 0) return MISS
        var rank = 0
        for ((key, count) in after) {
            if (key == target) continue
            if (ahead(squash(count.toDouble()), transTarget, pop[key] ?: 0, popTarget)) rank++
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
        byArtist: FloatArray,
        scale: Float,
    ): Int {
        val own =
            when {
                rowTarget != NextSongNet.UNKNOWN -> squash(chances[rowTarget].toDouble() * scale)
                artistTarget != NextSongNet.UNKNOWN -> squash(byArtist[artistTarget].toDouble() * scale)
                else -> 0.0
            }
        val score = maxOf(transTarget, own)
        if (score == 0.0) return MISS
        val popular = maxOf(popTarget, 0)
        var rank = 0
        for (row in 1 until songs.size) {
            if (row == rowTarget || row == rowAnchor) continue
            if (ahead(maxOf(boost[row], squash(chances[row].toDouble() * scale)), score, popOfRow[row], popular)) {
                rank++
                if (rank >= NextSongTraining.TOP) return rank
            }
        }
        for ((key, count) in after) {
            if (key == target || songs.row(key) != NextSongNet.UNKNOWN) continue
            val a = artistRow(key)
            val viaArtist = if (a != NextSongNet.UNKNOWN) squash(byArtist[a].toDouble() * scale) else 0.0
            if (ahead(maxOf(squash(count.toDouble()), viaArtist), score, pop[key] ?: 0, popular)) rank++
        }
        for (a in 1 until unrowed.size) {
            val list = unrowed[a]
            if (list.isEmpty()) continue
            val s = squash(byArtist[a].toDouble() * scale)
            if (s > score) {
                rank += list.size - (afterUnrowed[a] ?: 0) - (if (a == unrowedAnchorArtist) 1 else 0)
            } else if (s == score) {
                rank += list.count { it > popular }
            }
            if (rank >= NextSongTraining.TOP) return rank
        }
        return rank
    }

    private fun ahead(
        score: Double,
        targetScore: Double,
        popularity: Int,
        targetPopularity: Int,
    ): Boolean = score > targetScore || (score == targetScore && popularity > targetPopularity)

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
