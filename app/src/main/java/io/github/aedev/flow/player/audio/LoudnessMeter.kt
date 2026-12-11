package io.github.aedev.flow.player.audio

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * Fork: a song's integrated loudness by ITU-R BS.1770-4, the measure ReplayGain 2.0 and EBU R128
 * use. Each channel is K-weighted (a high shelf for how the head hears, then a high pass), its power
 * taken over 400 ms blocks that overlap by three quarters, and the blocks gated twice: at -70 LKFS,
 * then 10 LU under the level of what passed, so silence and quiet passages don't pull a song down.
 *
 * Feed it interleaved frames with [add]. [restart] begins a new stretch of the same song, such as
 * the next window of a long one: the filters start fresh and no block spans the gap.
 */
class LoudnessMeter(
    sampleRate: Int,
    private val channels: Int,
) {
    private val shelves = Array(channels) { Biquad.shelf(sampleRate) }
    private val highPasses = Array(channels) { Biquad.highPass(sampleRate) }
    private val weights = DoubleArray(channels) { if (channels == SURROUND_51.size) SURROUND_51[it] else 1.0 }
    private val segmentFrames = (sampleRate / SEGMENTS_PER_SECOND).coerceAtLeast(1)

    private var segmentPower = 0.0
    private var segmentFill = 0
    private val recent = DoubleArray(SEGMENTS_PER_BLOCK - 1)
    private var recentCount = 0
    private var blocks = DoubleArray(INITIAL_BLOCKS)
    private var blockCount = 0

    /** The first [frames] frames of [interleaved], each [channels] samples at a full scale of 1. */
    fun add(
        interleaved: FloatArray,
        frames: Int,
    ) {
        var index = 0
        repeat(frames) {
            var power = 0.0
            for (channel in 0 until channels) {
                val weighted = highPasses[channel].step(shelves[channel].step(interleaved[index++].toDouble()))
                power += weights[channel] * weighted * weighted
            }
            segmentPower += power
            if (++segmentFill == segmentFrames) closeSegment()
        }
    }

    fun restart() {
        shelves.forEach(Biquad::reset)
        highPasses.forEach(Biquad::reset)
        segmentPower = 0.0
        segmentFill = 0
        recentCount = 0
    }

    /** The gated loudness of everything added, in LKFS; null when nothing rose above silence. */
    fun integratedLkfs(): Double? {
        val absolute = (0 until blockCount).map { blocks[it] }.filter { loudness(it) > ABSOLUTE_GATE_LKFS }
        if (absolute.isEmpty()) return null
        val relativeGate = loudness(absolute.average()) - RELATIVE_GATE_LU
        val gated = absolute.filter { loudness(it) > relativeGate }
        return loudness(gated.average())
    }

    /** A 100 ms step: with the three before it, one 400 ms block. */
    private fun closeSegment() {
        val power = segmentPower / segmentFrames
        segmentPower = 0.0
        segmentFill = 0
        if (recentCount < recent.size) {
            recent[recentCount++] = power
            return
        }
        addBlock((recent.sum() + power) / SEGMENTS_PER_BLOCK)
        for (i in 0 until recent.size - 1) recent[i] = recent[i + 1]
        recent[recent.size - 1] = power
    }

    private fun addBlock(power: Double) {
        if (blockCount == blocks.size) blocks = blocks.copyOf(blocks.size * 2)
        blocks[blockCount++] = power
    }

    /** One second-order filter, transposed direct form II. */
    private class Biquad(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double,
    ) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun step(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        fun reset() {
            z1 = 0.0
            z2 = 0.0
        }

        companion object {
            // BS.1770's two stages, designed for any sample rate as libebur128 does.
            private const val SHELF_HZ = 1681.974450955533
            private const val SHELF_GAIN_DB = 3.999843853973347
            private const val SHELF_Q = 0.7071752369554196
            private const val SHELF_BAND = 0.4996667741545416
            private const val HIGH_PASS_HZ = 38.13547087602444
            private const val HIGH_PASS_Q = 0.5003270373238773

            fun shelf(sampleRate: Int): Biquad {
                val k = tan(PI * SHELF_HZ / sampleRate)
                val vh = 10.0.pow(SHELF_GAIN_DB / 20.0)
                val vb = vh.pow(SHELF_BAND)
                val a0 = 1.0 + k / SHELF_Q + k * k
                return Biquad(
                    b0 = (vh + vb * k / SHELF_Q + k * k) / a0,
                    b1 = 2.0 * (k * k - vh) / a0,
                    b2 = (vh - vb * k / SHELF_Q + k * k) / a0,
                    a1 = 2.0 * (k * k - 1.0) / a0,
                    a2 = (1.0 - k / SHELF_Q + k * k) / a0,
                )
            }

            fun highPass(sampleRate: Int): Biquad {
                val k = tan(PI * HIGH_PASS_HZ / sampleRate)
                val a0 = 1.0 + k / HIGH_PASS_Q + k * k
                return Biquad(
                    b0 = 1.0,
                    b1 = -2.0,
                    b2 = 1.0,
                    a1 = 2.0 * (k * k - 1.0) / a0,
                    a2 = (1.0 - k / HIGH_PASS_Q + k * k) / a0,
                )
            }
        }
    }

    private companion object {
        const val SEGMENTS_PER_SECOND = 10
        const val SEGMENTS_PER_BLOCK = 4
        const val INITIAL_BLOCKS = 4096
        const val ABSOLUTE_GATE_LKFS = -70.0
        const val RELATIVE_GATE_LU = 10.0

        /** 5.1 in Android's order (front left, right, centre, LFE, back left, right): the LFE is left out, the surrounds count more. */
        val SURROUND_51 = doubleArrayOf(1.0, 1.0, 1.0, 0.0, 1.41, 1.41)

        fun loudness(power: Double): Double = -0.691 + 10.0 * log10(power)
    }
}
