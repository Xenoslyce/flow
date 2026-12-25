package io.github.aedev.flow.data.recommendation.music.nextsong

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Fork (Milestone 2, A9): a small next-song model, after SASRec (Kang and McAuley, 2018), trained on the phone from the
 * owner's own ordered plays. One self-attention block reads the last [window] songs, the time of day joins the query, a
 * small feed-forward layer follows, and the guess is scored against the same tables it reads from, so the whole model is
 * a few megabytes of plain float arrays that train, save and score without a library. A song reads as its own row plus its
 * artist's, so a song the model never learned still means something through its artist. Row 0 of each table stands for
 * any song or artist the model doesn't know.
 */
internal class NextSongNet(
    val songs: Int,
    val artists: Int,
    /** Each song row's artist row. */
    val songArtist: IntArray,
    val dim: Int = DIM,
    val window: Int = WINDOW,
    val hidden: Int = HIDDEN,
) {
    val embed = FloatArray(songs * dim)
    val bias = FloatArray(songs)
    val artist = FloatArray(artists * dim)
    val pos = FloatArray(window * dim)
    val time = FloatArray(NextSongTime.BUCKETS * dim)
    val wq = FloatArray(dim * dim)
    val wk = FloatArray(dim * dim)
    val wv = FloatArray(dim * dim)
    val w1 = FloatArray(dim * hidden)
    val b1 = FloatArray(hidden)
    val w2 = FloatArray(hidden * dim)
    val b2 = FloatArray(dim)

    /** Every weight, in the order they are saved. */
    val weights: List<FloatArray> get() = listOf(embed, bias, artist, pos, time, wq, wk, wv, w1, b1, w2, b2)

    /** The weights every step touches; the song and artist tables change only in the rows a step used. */
    val dense: List<FloatArray> get() = listOf(pos, time, wq, wk, wv, w1, b1, w2, b2)

    // One pass's working state, kept so a training step allocates nothing.
    private var count = 0
    private var shift = 0
    private var bucket = 0
    private val ctx = IntArray(window)
    private val ctxArtist = IntArray(window)
    private val x = FloatArray(window * dim)
    private val q = FloatArray(dim)
    private val k = FloatArray(window * dim)
    private val v = FloatArray(window * dim)
    private val att = FloatArray(window)
    private val z = FloatArray(dim)
    private val pre = FloatArray(hidden)
    private val u = FloatArray(dim)
    private val scale = 1f / sqrt(dim.toFloat())

    fun init(seed: Int) {
        val random = Random(seed)

        fun fill(
            array: FloatArray,
            range: Float,
        ) {
            for (i in array.indices) array[i] = (random.nextFloat() * 2f - 1f) * range
        }
        fill(embed, EMBED_INIT)
        fill(artist, EMBED_INIT)
        fill(pos, EMBED_INIT)
        fill(time, EMBED_INIT)
        val square = sqrt(3f / dim)
        fill(wq, square)
        fill(wk, square)
        fill(wv, square)
        fill(w1, sqrt(6f / (dim + hidden)))
        fill(w2, sqrt(6f / (dim + hidden)) * OUT_INIT)
    }

    /**
     * Reads up to [window] plays of [seq] (song rows) and [seqArtists] (their artist rows), oldest first, ending just before
     * [end], for a guess made in time-of-day [timeBucket]; the newest play always sits in the last slot.
     */
    fun encode(
        seq: IntArray,
        seqArtists: IntArray,
        start: Int,
        end: Int,
        timeBucket: Int,
    ) {
        count = minOf(window, end - start)
        shift = window - count
        bucket = timeBucket
        val first = end - count
        for (i in 0 until count) {
            val song = seq[first + i]
            val by = seqArtists[first + i]
            ctx[i] = song
            ctxArtist[i] = by
            val row = song * dim
            val aRow = by * dim
            val at = (shift + i) * dim
            for (d in 0 until dim) x[i * dim + d] = embed[row + d] + artist[aRow + d] + pos[at + d]
        }
        val last = (count - 1) * dim
        project(x, last, wq, q, 0)
        for (i in 0 until count) {
            project(x, i * dim, wk, k, i * dim)
            project(x, i * dim, wv, v, i * dim)
        }
        var max = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            var s = 0f
            for (d in 0 until dim) s += q[d] * k[i * dim + d]
            att[i] = s * scale
            if (att[i] > max) max = att[i]
        }
        var sum = 0f
        for (i in 0 until count) {
            att[i] = exp(att[i] - max)
            sum += att[i]
        }
        for (i in 0 until count) att[i] /= sum
        val tRow = bucket * dim
        for (d in 0 until dim) {
            var c = 0f
            for (i in 0 until count) c += att[i] * v[i * dim + d]
            z[d] = x[last + d] + c + time[tRow + d]
        }
        for (h in 0 until hidden) pre[h] = b1[h]
        for (d in 0 until dim) {
            val zd = z[d]
            val row = d * hidden
            for (h in 0 until hidden) pre[h] += zd * w1[row + h]
        }
        for (d in 0 until dim) u[d] = z[d] + b2[d]
        for (h in 0 until hidden) {
            val p = pre[h]
            if (p <= 0f) continue
            val row = h * dim
            for (d in 0 until dim) u[d] += p * w2[row + d]
        }
    }

    /** The model's score for [song] after the last [encode]. */
    fun logit(song: Int): Float {
        var s = bias[song]
        val row = song * dim
        val aRow = songArtist[song] * dim
        for (d in 0 until dim) s += u[d] * (embed[row + d] + artist[aRow + d])
        return s
    }

    /** The score for "a song by [artistRow] the model has no row for", after the last [encode]: the artist's share of a song's. */
    fun artistLogit(artistRow: Int): Float {
        var s = 0f
        val row = artistRow * dim
        for (d in 0 until dim) s += u[d] * artist[row + d]
        return s
    }

    /**
     * Chances after the last [encode]: every known song into [out], and for each artist one unknown song of theirs into
     * [byArtist], both against the known songs' total. The unknown rows get none.
     */
    fun chances(
        out: FloatArray,
        byArtist: FloatArray,
    ) {
        var max = Float.NEGATIVE_INFINITY
        for (song in 1 until songs) {
            out[song] = logit(song)
            if (out[song] > max) max = out[song]
        }
        var sum = 0.0
        for (song in 1 until songs) {
            out[song] = exp(out[song] - max)
            sum += out[song]
        }
        out[0] = 0f
        for (song in 1 until songs) out[song] = (out[song] / sum).toFloat()
        byArtist[0] = 0f
        for (a in 1 until artists) byArtist[a] = (exp((artistLogit(a) - max).toDouble()) / sum).toFloat()
    }

    /**
     * One sampled-softmax step toward [target] against [negatives] (the first [negativeCount]), after [encode]. Fills [grads]
     * and returns the step's loss.
     */
    fun backward(
        target: Int,
        negatives: IntArray,
        negativeCount: Int,
        grads: NextSongGrads,
    ): Float {
        val logits = grads.logits
        logits[0] = logit(target)
        var max = logits[0]
        for (c in 0 until negativeCount) {
            logits[c + 1] = logit(negatives[c])
            if (logits[c + 1] > max) max = logits[c + 1]
        }
        var sum = 0f
        for (c in 0..negativeCount) {
            logits[c] = exp(logits[c] - max)
            sum += logits[c]
        }
        val loss = -ln(logits[0] / sum)
        val du = grads.du
        du.fill(0f)
        for (c in 0..negativeCount) {
            val g = logits[c] / sum - if (c == 0) 1f else 0f
            val song = if (c == 0) target else negatives[c - 1]
            val slot = grads.slot(song)
            val aSlot = grads.artistSlot(songArtist[song])
            grads.biasRows[slot] += g
            val row = song * dim
            val aRow = songArtist[song] * dim
            for (d in 0 until dim) {
                du[d] += g * (embed[row + d] + artist[aRow + d])
                grads.rows[slot * dim + d] += g * u[d]
                grads.artistRows[aSlot * dim + d] += g * u[d]
            }
        }
        backThroughBlock(du, grads)
        return loss
    }

    private fun backThroughBlock(
        du: FloatArray,
        grads: NextSongGrads,
    ) {
        val dz = grads.dz
        du.copyInto(dz)
        for (d in 0 until dim) grads.b2[d] += du[d]
        val dpre = grads.dpre
        for (h in 0 until hidden) {
            val p = pre[h]
            if (p <= 0f) {
                dpre[h] = 0f
                continue
            }
            val row = h * dim
            var s = 0f
            for (d in 0 until dim) {
                grads.w2[row + d] += p * du[d]
                s += du[d] * w2[row + d]
            }
            dpre[h] = s
            grads.b1[h] += s
        }
        for (d in 0 until dim) {
            val row = d * hidden
            var s = 0f
            for (h in 0 until hidden) {
                grads.w1[row + h] += z[d] * dpre[h]
                s += dpre[h] * w1[row + h]
            }
            dz[d] += s
        }
        val tRow = bucket * dim
        for (d in 0 until dim) grads.time[tRow + d] += dz[d]
        val dx = grads.dx
        dx.fill(0f, 0, count * dim)
        val last = (count - 1) * dim
        for (d in 0 until dim) dx[last + d] += dz[d]
        val dk = grads.dk
        var dot = 0f
        for (i in 0 until count) {
            var s = 0f
            for (d in 0 until dim) s += dz[d] * v[i * dim + d]
            dk[i] = s
            dot += att[i] * s
        }
        val dq = grads.dq
        dq.fill(0f)
        val dv = grads.dv
        for (i in 0 until count) {
            val de = att[i] * (dk[i] - dot) * scale
            for (d in 0 until dim) {
                dq[d] += de * k[i * dim + d]
                dv[d] = att[i] * dz[d]
                grads.dkRow[d] = de * q[d]
            }
            back(x, i * dim, wk, grads.dkRow, grads.wk, dx)
            back(x, i * dim, wv, dv, grads.wv, dx)
        }
        back(x, last, wq, dq, grads.wq, dx)
        for (i in 0 until count) {
            val slot = grads.slot(ctx[i])
            val aSlot = grads.artistSlot(ctxArtist[i])
            val at = (shift + i) * dim
            for (d in 0 until dim) {
                val g = dx[i * dim + d]
                grads.rows[slot * dim + d] += g
                grads.artistRows[aSlot * dim + d] += g
                grads.pos[at + d] += g
            }
        }
    }

    /** out = input row times [w]. */
    private fun project(
        input: FloatArray,
        at: Int,
        w: FloatArray,
        out: FloatArray,
        outAt: Int,
    ) {
        out.fill(0f, outAt, outAt + dim)
        for (d in 0 until dim) {
            val xd = input[at + d]
            val row = d * dim
            for (j in 0 until dim) out[outAt + j] += xd * w[row + j]
        }
    }

    /** For out = input row times w: adds the weight gradient into [gw] and the input gradient into [dx] at the same row. */
    private fun back(
        input: FloatArray,
        at: Int,
        w: FloatArray,
        dout: FloatArray,
        gw: FloatArray,
        dx: FloatArray,
    ) {
        for (d in 0 until dim) {
            val xd = input[at + d]
            val row = d * dim
            var s = 0f
            for (j in 0 until dim) {
                gw[row + j] += xd * dout[j]
                s += dout[j] * w[row + j]
            }
            dx[at + d] += s
        }
    }

    companion object {
        const val DIM = 32
        const val WINDOW = 16
        const val HIDDEN = 64
        const val UNKNOWN = 0
        private const val EMBED_INIT = 0.05f
        private const val OUT_INIT = 0.1f
    }
}

/** Time of day in three-hour steps, split by weekday and weekend: the model's sense of when. */
internal object NextSongTime {
    const val BUCKETS = 16
    private const val HOURS_PER_BUCKET = 3

    fun bucket(
        atMs: Long,
        zone: java.time.ZoneId,
    ): Int {
        val local =
            java.time.Instant
                .ofEpochMilli(atMs)
                .atZone(zone)
        val weekend = local.dayOfWeek == java.time.DayOfWeek.SATURDAY || local.dayOfWeek == java.time.DayOfWeek.SUNDAY
        return local.hour / HOURS_PER_BUCKET + if (weekend) BUCKETS / 2 else 0
    }
}
