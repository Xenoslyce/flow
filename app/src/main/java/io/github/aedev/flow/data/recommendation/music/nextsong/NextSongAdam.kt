package io.github.aedev.flow.data.recommendation.music.nextsong

import kotlin.math.pow
import kotlin.math.sqrt

/** The song or artist rows one training step touched, each with its gradient row and bias gradient. */
internal class NextSongRows(
    tableRows: Int,
    capacity: Int,
    private val dim: Int,
) {
    val grads = FloatArray(capacity * dim)
    val biasGrads = FloatArray(capacity)
    val rowOf = IntArray(capacity)
    var used = 0
        private set
    private val slotOf = IntArray(tableRows) { -1 }

    /** The scratch slot for table row [row], made on first use this step. */
    fun slot(row: Int): Int {
        val known = slotOf[row]
        if (known >= 0) return known
        val slot = used++
        slotOf[row] = slot
        rowOf[slot] = row
        return slot
    }

    fun clear() {
        grads.fill(0f, 0, used * dim)
        biasGrads.fill(0f, 0, used)
        for (i in 0 until used) slotOf[rowOf[i]] = -1
        used = 0
    }
}

/** One training step's gradients: full arrays for the small weights, and only the song and artist rows the step touched. */
internal class NextSongGrads(
    net: NextSongNet,
    negatives: Int,
) {
    private val dim = net.dim
    val pos = FloatArray(net.pos.size)
    val time = FloatArray(net.time.size)
    val wq = FloatArray(net.wq.size)
    val wk = FloatArray(net.wk.size)
    val wv = FloatArray(net.wv.size)
    val w1 = FloatArray(net.w1.size)
    val b1 = FloatArray(net.b1.size)
    val w2 = FloatArray(net.w2.size)
    val b2 = FloatArray(net.b2.size)

    /** Same order as [NextSongNet.dense]. */
    val dense: List<FloatArray> = listOf(pos, time, wq, wk, wv, w1, b1, w2, b2)

    private val capacity = net.window + negatives + 1
    val logits = FloatArray(negatives + 1)
    val du = FloatArray(dim)
    val dz = FloatArray(dim)
    val dq = FloatArray(dim)
    val dv = FloatArray(dim)
    val dkRow = FloatArray(dim)
    val dk = FloatArray(net.window)
    val dpre = FloatArray(net.hidden)
    val dx = FloatArray(net.window * dim)
    val songRows = NextSongRows(net.songs, capacity, dim)
    val artistTableRows = NextSongRows(net.artists, capacity, dim)
    val rows get() = songRows.grads
    val biasRows get() = songRows.biasGrads
    val artistRows get() = artistTableRows.grads

    fun slot(song: Int): Int = songRows.slot(song)

    fun artistSlot(artist: Int): Int = artistTableRows.slot(artist)

    fun clear() {
        for (array in dense) array.fill(0f)
        songRows.clear()
        artistTableRows.clear()
    }
}

/** Adam (Kingma and Ba, 2015), updating table rows only when a step used them, so a step costs the same for any library size. */
internal class NextSongAdam(
    private val net: NextSongNet,
    private val rate: Float = RATE,
) {
    private val firstDense = net.dense.map { FloatArray(it.size) }
    private val secondDense = net.dense.map { FloatArray(it.size) }
    private val songMoments = Moments(net.embed.size, net.bias.size)
    private val artistMoments = Moments(net.artist.size, 0)
    private var steps = 0

    private class Moments(
        table: Int,
        biases: Int,
    ) {
        val first = FloatArray(table)
        val second = FloatArray(table)
        val firstBias = FloatArray(biases)
        val secondBias = FloatArray(biases)
    }

    fun step(grads: NextSongGrads) {
        steps++
        val lr = (rate * sqrt(1.0 - BETA2.pow(steps)) / (1.0 - BETA1.pow(steps))).toFloat()
        val weights = net.dense
        for (i in weights.indices) {
            val w = weights[i]
            val g = grads.dense[i]
            for (j in w.indices) w[j] -= move(g[j], firstDense[i], secondDense[i], j, lr)
        }
        rows(grads.songRows, net.embed, net.bias, songMoments, lr)
        rows(grads.artistTableRows, net.artist, null, artistMoments, lr)
        grads.clear()
    }

    private fun rows(
        touched: NextSongRows,
        table: FloatArray,
        biases: FloatArray?,
        moments: Moments,
        lr: Float,
    ) {
        val dim = net.dim
        for (slot in 0 until touched.used) {
            val row = touched.rowOf[slot]
            val at = row * dim
            for (d in 0 until dim) table[at + d] -= move(touched.grads[slot * dim + d], moments.first, moments.second, at + d, lr)
            if (biases != null) biases[row] -= move(touched.biasGrads[slot], moments.firstBias, moments.secondBias, row, lr)
        }
    }

    private fun move(
        g: Float,
        first: FloatArray,
        second: FloatArray,
        at: Int,
        lr: Float,
    ): Float {
        first[at] = B1 * first[at] + (1f - B1) * g
        second[at] = B2 * second[at] + (1f - B2) * g * g
        return lr * first[at] / (sqrt(second[at]) + EPSILON)
    }

    private companion object {
        const val RATE = 0.002f
        const val BETA1 = 0.9
        const val BETA2 = 0.999
        const val B1 = 0.9f
        const val B2 = 0.999f
        const val EPSILON = 1e-8f
    }
}
