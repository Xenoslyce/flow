package io.github.aedev.flow.data.recommendation.music.nextsong

import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import kotlin.random.Random

/** Plays oldest first, as song key hashes and times, with back-to-back plays of one song folded into one. */
internal class NextSongPlays private constructor(
    val keys: LongArray,
    val times: LongArray,
) {
    val size: Int get() = keys.size

    /** True when play [at] followed the one before it in the same listening session. */
    fun follows(at: Int): Boolean = at > 0 && times[at] - times[at - 1] in 1..MusicBrainParams.SESSION_GAP_MS

    class Builder {
        private var keys = LongArray(CHUNK)
        private var times = LongArray(CHUNK)
        private var count = 0

        /** Takes plays oldest first. */
        fun add(
            key: Long,
            atMs: Long,
        ) {
            if (count > 0 && keys[count - 1] == key) {
                times[count - 1] = atMs
                return
            }
            if (count == keys.size) {
                keys = keys.copyOf(count * 2)
                times = times.copyOf(count * 2)
            }
            keys[count] = key
            times[count] = atMs
            count++
        }

        fun build() = NextSongPlays(keys.copyOf(count), times.copyOf(count))
    }

    private companion object {
        const val CHUNK = 4096
    }
}

/** The songs the model has a row for, the most played first; every other song reads as [NextSongNet.UNKNOWN]. */
internal class NextSongVocab(
    val sortedKeys: LongArray,
    val rows: IntArray,
) {
    val songs: Int = sortedKeys.size + 1
    private val keyOfRow = LongArray(songs).also { out -> sortedKeys.indices.forEach { out[rows[it]] = sortedKeys[it] } }

    fun row(key: Long): Int {
        val at = sortedKeys.binarySearch(key)
        return if (at < 0) NextSongNet.UNKNOWN else rows[at]
    }

    fun keyOf(row: Int): Long = keyOfRow[row]

    companion object {
        /** Songs played at least [NextSongConfig.minPlays] times among the first [until] plays, capped at [NextSongConfig.maxSongs]. */
        fun of(
            keys: LongArray,
            until: Int,
            config: NextSongConfig,
        ): NextSongVocab {
            val counts = HashMap<Long, Int>()
            for (i in 0 until until) counts.merge(keys[i], 1, Int::plus)
            val kept =
                counts.entries
                    .filter { it.value >= config.minPlays }
                    .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key })
                    .take(config.maxSongs - 1)
            val byKey = kept.mapIndexed { i, e -> e.key to i + 1 }.sortedBy { it.first }
            return NextSongVocab(LongArray(byKey.size) { byKey[it].first }, IntArray(byKey.size) { byKey[it].second })
        }
    }
}

internal data class NextSongConfig(
    val epochs: Int = 5,
    val negatives: Int = 128,
    val maxSongs: Int = 30_000,
    val minPlays: Int = 2,
    val trainShare: Double = 0.9,
    val maxTests: Int = 3_000,
    val seed: Int = 7,
)

/**
 * How the model did on the owner's later plays, against "what came right after this song" alone: how often the real next song
 * was in each one's top 10. [scale] turns the model's chance into the transition score's range, picked on the first half
 * of the later plays and judged on the second, so the verdict isn't tuned on what it's judged by.
 */
internal class NextSongReplay(
    val tested: Int,
    val transitionHits: Int,
    val modelHits: Int,
    val scale: Float,
) {
    val wins: Boolean get() = tested >= MIN_TESTS && modelHits > transitionHits

    companion object {
        const val MIN_TESTS = 200
    }
}

internal class NextSongFit(
    val vocab: NextSongVocab,
    val net: NextSongNet?,
    val replay: NextSongReplay,
)

/**
 * Fork (Milestone 2, A9): trains [NextSongNet] on the earlier plays, replays the later ones against transitions, and, only
 * if the model wins, trains on the later plays too so the newest listening counts. [keepGoing] is asked often; false stops
 * the run and nothing is kept.
 */
internal class NextSongTraining(
    private val plays: NextSongPlays,
    private val config: NextSongConfig = NextSongConfig(),
) {
    private val size = plays.size
    private val cut = (size * config.trainShare).toInt()

    /** Where each play's context begins: the start of its listening session. */
    private val starts =
        IntArray(size).also { out ->
            for (t in 1 until size) out[t] = if (plays.follows(t)) out[t - 1] else t
        }

    fun run(keepGoing: () -> Boolean): NextSongFit? {
        val vocab = NextSongVocab.of(plays.keys, cut, config)
        if (vocab.songs < MIN_SONGS) return NextSongFit(vocab, null, NextSongReplay(0, 0, 0, 0f))
        val ids = IntArray(size) { vocab.row(plays.keys[it]) }
        val net = NextSongNet(vocab.songs).apply { init(config.seed) }
        val adam = NextSongAdam(net)
        val grads = NextSongGrads(net, config.negatives)
        val random = Random(config.seed)
        if (!train(net, adam, grads, ids, targets(ids, 1, cut), random, keepGoing)) return null
        val replay = replay(net, vocab, ids, keepGoing) ?: return null
        if (replay.wins && !train(net, adam, grads, ids, targets(ids, cut, size), random, keepGoing)) return null
        return NextSongFit(vocab, net, replay)
    }

    private fun targets(
        ids: IntArray,
        from: Int,
        until: Int,
    ): IntArray = (from until until).filter { plays.follows(it) && ids[it] != NextSongNet.UNKNOWN }.toIntArray()

    private fun train(
        net: NextSongNet,
        adam: NextSongAdam,
        grads: NextSongGrads,
        ids: IntArray,
        targets: IntArray,
        random: Random,
        keepGoing: () -> Boolean,
    ): Boolean {
        val negatives = IntArray(config.negatives)
        repeat(config.epochs) {
            targets.shuffle(random)
            for ((step, t) in targets.withIndex()) {
                if (step % CHECK_EVERY == 0 && !keepGoing()) return false
                val target = ids[t]
                for (c in negatives.indices) {
                    var song = 1 + random.nextInt(net.songs - 1)
                    if (song == target && net.songs > 2) song = 1 + (song % (net.songs - 1))
                    negatives[c] = song
                }
                net.encode(ids, starts[t], t)
                net.backward(target, negatives, negatives.size, grads)
                adam.step(grads)
            }
        }
        return true
    }

    private fun replay(
        net: NextSongNet,
        vocab: NextSongVocab,
        ids: IntArray,
        keepGoing: () -> Boolean,
    ): NextSongReplay? {
        val keys = plays.keys
        val pop = HashMap<Long, Int>()
        for (t in 0 until cut) pop.merge(keys[t], 1, Int::plus)
        val next = HashMap<Long, HashMap<Long, Int>>()
        for (t in 1 until cut) if (plays.follows(t)) next.getOrPut(keys[t - 1]) { HashMap() }.merge(keys[t], 1, Int::plus)
        val ranks = NextSongRanks(vocab, pop)
        val all = (cut until size).filter { plays.follows(it) }
        val step = maxOf(1, all.size / config.maxTests)
        val tests = all.filterIndexed { i, _ -> i % step == 0 }
        val chances = FloatArray(vocab.songs)
        val half = tests.size / 2
        val transitionHits = IntArray(2)
        val modelHits = Array(2) { IntArray(SCALES.size) }
        for ((i, t) in tests.withIndex()) {
            if (i % CHECK_EVERY == 0 && !keepGoing()) return null
            val part = if (i < half) 0 else 1
            val after = next[keys[t - 1]].orEmpty()
            ranks.aim(keys[t - 1], keys[t], after)
            if (ranks.transitionRank() < TOP) transitionHits[part]++
            net.encode(ids, starts[t], t)
            net.chances(chances)
            for (s in SCALES.indices) if (ranks.modelRank(chances, SCALES[s]) < TOP) modelHits[part][s]++
        }
        ranks.aim(0L, 0L, emptyMap())
        val best = SCALES.indices.maxBy { modelHits[0][it] }
        return NextSongReplay(tests.size - half, transitionHits[1], modelHits[1][best], SCALES[best])
    }

    companion object {
        const val TOP = 10
        private const val CHECK_EVERY = 256
        private const val MIN_SONGS = 50

        /** Candidate scales from a model chance to a transition-sized score: a 1% chance times 100 scores like one seen follow. */
        val SCALES = floatArrayOf(3f, 10f, 30f, 100f)
    }
}
