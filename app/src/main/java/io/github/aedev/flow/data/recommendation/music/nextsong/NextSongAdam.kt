package io.github.aedev.flow.data.recommendation.music.nextsong

import kotlin.math.pow
import kotlin.math.sqrt

/** One training step's gradients: full arrays for the small weights, and only the song rows the step touched. */
internal class NextSongGrads(
    net: NextSongNet,
    negatives: Int,
) {
    private val dim = net.dim
    val pos = FloatArray(net.pos.size)
    val wq = FloatArray(net.wq.size)
    val wk = FloatArray(net.wk.size)
    val wv = FloatArray(net.wv.size)
    val w1 = FloatArray(net.w1.size)
    val b1 = FloatArray(net.b1.size)
    val w2 = FloatArray(net.w2.size)
    val b2 = FloatArray(net.b2.size)

    /** Same order as [NextSongNet.dense]. */
    val dense: List<FloatArray> = listOf(pos, wq, wk, wv, w1, b1, w2, b2)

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
    val rows = FloatArray(capacity * dim)
    val biasRows = FloatArray(capacity)
    val songOf = IntArray(capacity)
    var used = 0
        private set
    private val slotOf = IntArray(net.songs) { -1 }

    /** The scratch row for [song], made on first use this step. */
    fun slot(song: Int): Int {
        val known = slotOf[song]
        if (known >= 0) return known
        val slot = used++
        slotOf[song] = slot
        songOf[slot] = song
        return slot
    }

    fun clear() {
        for (array in dense) array.fill(0f)
        rows.fill(0f, 0, used * dim)
        biasRows.fill(0f, 0, used)
        for (i in 0 until used) slotOf[songOf[i]] = -1
        used = 0
    }
}

/** Adam (Kingma and Ba, 2015), updating song rows only when a step used them, so a step costs the same for any library size. */
internal class NextSongAdam(
    private val net: NextSongNet,
    private val rate: Float = RATE,
) {
    private val firstDense = net.dense.map { FloatArray(it.size) }
    private val secondDense = net.dense.map { FloatArray(it.size) }
    private val firstEmbed = FloatArray(net.embed.size)
    private val secondEmbed = FloatArray(net.embed.size)
    private val firstBias = FloatArray(net.bias.size)
    private val secondBias = FloatArray(net.bias.size)
    private var steps = 0

    fun step(grads: NextSongGrads) {
        steps++
        val lr = (rate * sqrt(1.0 - BETA2.pow(steps)) / (1.0 - BETA1.pow(steps))).toFloat()
        val weights = net.dense
        for (i in weights.indices) {
            val w = weights[i]
            val g = grads.dense[i]
            for (j in w.indices) w[j] -= move(g[j], firstDense[i], secondDense[i], j, lr)
        }
        val dim = net.dim
        for (slot in 0 until grads.used) {
            val song = grads.songOf[slot]
            val row = song * dim
            for (d in 0 until dim) net.embed[row + d] -= move(grads.rows[slot * dim + d], firstEmbed, secondEmbed, row + d, lr)
            net.bias[song] -= move(grads.biasRows[slot], firstBias, secondBias, song, lr)
        }
        grads.clear()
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
