package io.github.aedev.flow.data.recommendation.music.nextsong

import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import java.time.ZoneId
import kotlin.random.Random

/**
 * Plays oldest first, as song and artist key hashes and times, with back-to-back plays of one song folded into one. A
 * song skipped just before a play is kept beside that play, as a "not this" for what came before it.
 */
internal class NextSongPlays private constructor(
    val keys: LongArray,
    val artists: LongArray,
    val times: LongArray,
    private val skipStart: IntArray,
    private val skipKeys: LongArray,
) {
    val size: Int get() = keys.size

    /** True when play [at] followed the one before it in the same listening session. */
    fun follows(at: Int): Boolean = at > 0 && times[at] - times[at - 1] in 1..MusicBrainParams.SESSION_GAP_MS

    /** Songs skipped right before play [at], in the same session. */
    fun skippedBefore(at: Int): LongArray = skipKeys.copyOfRange(skipStart[at], skipStart[at + 1])

    class Builder {
        private var keys = LongArray(CHUNK)
        private var artists = LongArray(CHUNK)
        private var times = LongArray(CHUNK)
        private var count = 0
        private val skipOwner = ArrayList<Int>()
        private val skipped = ArrayList<Long>()
        private val pending = ArrayList<Pair<Long, Long>>()

        /** Takes plays oldest first. */
        fun add(
            key: Long,
            artist: Long,
            atMs: Long,
        ) {
            if (count > 0 && keys[count - 1] == key) {
                times[count - 1] = atMs
                pending.clear()
                return
            }
            if (count == keys.size) {
                keys = keys.copyOf(count * 2)
                artists = artists.copyOf(count * 2)
                times = times.copyOf(count * 2)
            }
            for ((song, at) in pending) {
                if (song != key && atMs - at in 0..MusicBrainParams.SESSION_GAP_MS) {
                    skipOwner += count
                    skipped += song
                }
            }
            pending.clear()
            keys[count] = key
            artists[count] = artist
            times[count] = atMs
            count++
        }

        /** A song skipped at [atMs], in time order with the plays. */
        fun skip(
            key: Long,
            atMs: Long,
        ) {
            pending += key to atMs
        }

        fun build(): NextSongPlays {
            val start = IntArray(count + 1)
            for (owner in skipOwner) start[owner + 1]++
            for (i in 0 until count) start[i + 1] += start[i]
            return NextSongPlays(keys.copyOf(count), artists.copyOf(count), times.copyOf(count), start, skipped.toLongArray())
        }
    }

    private companion object {
        const val CHUNK = 4096
    }
}

/** Keys to table rows, the most played first; every other key reads as [NextSongNet.UNKNOWN]. */
internal class NextSongKeys(
    val sortedKeys: LongArray,
    val rows: IntArray,
) {
    val size: Int = sortedKeys.size + 1
    private val keyOfRow = LongArray(size).also { out -> sortedKeys.indices.forEach { out[rows[it]] = sortedKeys[it] } }

    fun row(key: Long): Int {
        val at = sortedKeys.binarySearch(key)
        return if (at < 0) NextSongNet.UNKNOWN else rows[at]
    }

    fun keyOf(row: Int): Long = keyOfRow[row]

    companion object {
        /** The keys of [keys] seen at least [minPlays] times among the first [until], at most [max] - 1 of them. */
        fun of(
            keys: LongArray,
            until: Int,
            minPlays: Int,
            max: Int,
        ): NextSongKeys {
            val counts = HashMap<Long, Int>()
            for (i in 0 until until) counts.merge(keys[i], 1, Int::plus)
            val kept =
                counts.entries
                    .filter { it.value >= minPlays }
                    .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key })
                    .take(max - 1)
            val byKey = kept.mapIndexed { i, e -> e.key to i + 1 }.sortedBy { it.first }
            return NextSongKeys(LongArray(byKey.size) { byKey[it].first }, IntArray(byKey.size) { byKey[it].second })
        }
    }
}

/** The songs and artists the model has rows for, and each song row's artist row. */
internal class NextSongVocab(
    val songs: NextSongKeys,
    val artists: NextSongKeys,
    val songArtist: IntArray,
) {
    companion object {
        fun of(
            plays: NextSongPlays,
            until: Int,
            config: NextSongConfig,
        ): NextSongVocab {
            val songs = NextSongKeys.of(plays.keys, until, config.minPlays, config.maxSongs)
            val artists = NextSongKeys.of(plays.artists, until, config.minPlays, config.maxArtists)
            val songArtist = IntArray(songs.size)
            for (i in 0 until until) {
                val row = songs.row(plays.keys[i])
                if (row != NextSongNet.UNKNOWN) songArtist[row] = artists.row(plays.artists[i])
            }
            return NextSongVocab(songs, artists, songArtist)
        }
    }
}

internal data class NextSongConfig(
    val epochs: Int = 5,
    val negatives: Int = 256,
    val maxSongs: Int = 30_000,
    val maxArtists: Int = 10_000,
    val minPlays: Int = 2,
    val trainShare: Double = 0.9,
    val maxTests: Int = 3_000,
    val seed: Int = 7,
    val zone: ZoneId = ZoneId.systemDefault(),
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
    private val buckets = IntArray(size) { NextSongTime.bucket(plays.times[it], config.zone) }

    fun run(keepGoing: () -> Boolean): NextSongFit? {
        val vocab = NextSongVocab.of(plays, cut, config)
        if (vocab.songs.size < MIN_SONGS) return NextSongFit(vocab, null, NextSongReplay(0, 0, 0, 0f))
        val ids = IntArray(size) { vocab.songs.row(plays.keys[it]) }
        val by = IntArray(size) { vocab.artists.row(plays.artists[it]) }
        val net = NextSongNet(vocab.songs.size, vocab.artists.size, vocab.songArtist).apply { init(config.seed) }
        val step = Step(net, ids, by, vocab, Random(config.seed))
        if (!step.train(targets(ids, 1, cut), keepGoing)) return null
        val replay = NextSongReplayRun(plays, vocab, ids, by, starts, buckets, cut, config).run(net, keepGoing) ?: return null
        if (replay.wins && !step.train(targets(ids, cut, size), keepGoing)) return null
        return NextSongFit(vocab, net, replay)
    }

    private fun targets(
        ids: IntArray,
        from: Int,
        until: Int,
    ): IntArray = (from until until).filter { plays.follows(it) && ids[it] != NextSongNet.UNKNOWN }.toIntArray()

    private inner class Step(
        private val net: NextSongNet,
        private val ids: IntArray,
        private val by: IntArray,
        private val vocab: NextSongVocab,
        private val random: Random,
    ) {
        private val adam = NextSongAdam(net)
        private val grads = NextSongGrads(net, config.negatives)
        private val negatives = IntArray(config.negatives)

        fun train(
            targets: IntArray,
            keepGoing: () -> Boolean,
        ): Boolean {
            repeat(config.epochs) {
                targets.shuffle(random)
                for ((done, t) in targets.withIndex()) {
                    if (done % CHECK_EVERY == 0 && !keepGoing()) return false
                    val target = ids[t]
                    var filled = 0
                    for (skipped in plays.skippedBefore(t)) {
                        val row = vocab.songs.row(skipped)
                        if (row != NextSongNet.UNKNOWN && row != target && filled < MAX_SKIPS) negatives[filled++] = row
                    }
                    while (filled < negatives.size) {
                        var song = 1 + random.nextInt(net.songs - 1)
                        if (song == target && net.songs > 2) song = 1 + (song % (net.songs - 1))
                        negatives[filled++] = song
                    }
                    net.encode(ids, by, starts[t], t, buckets[t])
                    net.backward(target, negatives, negatives.size, grads)
                    adam.step(grads)
                }
            }
            return true
        }
    }

    companion object {
        const val TOP = 10
        const val CHECK_EVERY = 256
        private const val MIN_SONGS = 50
        private const val MAX_SKIPS = 8

        /** Candidate scales from a model chance to a transition-sized score: a 1% chance times 100 scores like one seen follow. */
        val SCALES = floatArrayOf(3f, 10f, 30f, 100f)
    }
}
