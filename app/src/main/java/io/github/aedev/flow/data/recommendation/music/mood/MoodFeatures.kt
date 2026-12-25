package io.github.aedev.flow.data.recommendation.music.mood

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fork (Milestone 2): YAMNet's front end, as its own code computes it. Sound at [RATE] goes through a 25 ms Hann window
 * every 10 ms, a 512-point FFT and 64 mel bands from 125 to 7,500 Hz, logged; the model reads 0.96 s patches of that.
 */
internal object MoodFeatures {
    const val RATE = 16_000
    const val BANDS = 64
    const val PATCH_FRAMES = 96
    private const val WINDOW = 400
    private const val HOP = 160
    private const val FFT = 512
    private const val BINS = FFT / 2 + 1
    private const val LOW_HZ = 125.0
    private const val HIGH_HZ = 7_500.0
    private const val LOG_OFFSET = 0.001f

    private val hann = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / WINDOW)).toFloat() }
    private val mel = melMatrix()
    private val twiddleRe = DoubleArray(FFT / 2) { cos(-2 * PI * it / FFT) }
    private val twiddleIm = DoubleArray(FFT / 2) { sin(-2 * PI * it / FFT) }

    /** The log-mel frames of [wave] (mono at [RATE]), [BANDS] values each, frame after frame. */
    fun logMel(wave: FloatArray): Array<FloatArray> {
        val frames = if (wave.size < WINDOW) 0 else 1 + (wave.size - WINDOW) / HOP
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        return Array(frames) { frame ->
            re.fill(0.0)
            im.fill(0.0)
            val start = frame * HOP
            for (i in 0 until WINDOW) re[i] = (wave[start + i] * hann[i]).toDouble()
            fft(re, im)
            val out = FloatArray(BANDS)
            for (bin in 1 until BINS) {
                val magnitude = sqrt(re[bin] * re[bin] + im[bin] * im[bin]).toFloat()
                val row = mel[bin]
                for (band in 0 until BANDS) out[band] += magnitude * row[band]
            }
            for (band in 0 until BANDS) out[band] = ln(out[band] + LOG_OFFSET)
            out
        }
    }

    /** The patches the model reads, [PATCH_FRAMES] frames each, every [hopFrames] frames (YAMNet's own hop is 48). */
    fun patches(
        frames: Array<FloatArray>,
        hopFrames: Int,
    ): List<FloatArray> {
        if (frames.size < PATCH_FRAMES) return emptyList()
        return (0..(frames.size - PATCH_FRAMES) / hopFrames).map { p ->
            FloatArray(PATCH_FRAMES * BANDS).also { patch ->
                for (f in 0 until PATCH_FRAMES) frames[p * hopFrames + f].copyInto(patch, f * BANDS)
            }
        }
    }

    /**
     * [samples] (mono at [rate]) as mono at [RATE]: a windowed-sinc low-pass under the new Nyquist, then linear steps.
     * Mood and genre don't need studio resampling, only no folded-back treble.
     */
    fun resample(
        samples: FloatArray,
        rate: Int,
    ): FloatArray {
        if (rate == RATE) return samples
        val filtered = if (rate > RATE) lowPass(samples, CUTOFF_HZ / rate) else samples
        val step = rate.toDouble() / RATE
        val count = ((samples.size - 1) / step).toInt() + 1
        return FloatArray(count) { i ->
            val at = i * step
            val lo = at.toInt()
            val hi = minOf(lo + 1, filtered.size - 1)
            val t = (at - lo).toFloat()
            filtered[lo] * (1 - t) + filtered[hi] * t
        }
    }

    private const val CUTOFF_HZ = 7_600.0
    private const val TAPS = 31

    private fun lowPass(
        samples: FloatArray,
        cutoff: Double,
    ): FloatArray {
        val half = TAPS / 2
        val kernel =
            DoubleArray(TAPS) { i ->
                val n = i - half
                val sinc = if (n == 0) 2 * cutoff else sin(2 * PI * cutoff * n) / (PI * n)
                sinc * (0.54 - 0.46 * cos(2 * PI * i / (TAPS - 1)))
            }
        val sum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= sum
        return FloatArray(samples.size) { i ->
            var acc = 0.0
            for (k in 0 until TAPS) {
                val j = i + k - half
                if (j >= 0 && j < samples.size) acc += samples[j] * kernel[k]
            }
            acc.toFloat()
        }
    }

    /** tf.signal.linear_to_mel_weight_matrix: HTK mels, triangles between evenly spaced mel edges, nothing at 0 Hz. */
    private fun melMatrix(): Array<FloatArray> {
        fun toMel(hz: Double) = 1127.0 * ln(1.0 + hz / 700.0)
        val low = toMel(LOW_HZ)
        val high = toMel(HIGH_HZ)
        val edges = DoubleArray(BANDS + 2) { low + (high - low) * it / (BANDS + 1) }
        return Array(BINS) { bin ->
            FloatArray(BANDS).also { row ->
                if (bin == 0) return@also
                val m = toMel(RATE / 2.0 * bin / (BINS - 1))
                for (band in 0 until BANDS) {
                    val up = (m - edges[band]) / (edges[band + 1] - edges[band])
                    val down = (edges[band + 2] - m) / (edges[band + 2] - edges[band + 1])
                    row[band] = maxOf(0.0, minOf(up, down)).toFloat()
                }
            }
        }
    }

    /** In-place radix-2 FFT of [FFT] points. */
    private fun fft(
        re: DoubleArray,
        im: DoubleArray,
    ) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var len = 2
        while (len <= n) {
            val stride = n / len
            for (start in 0 until n step len) {
                for (k in 0 until len / 2) {
                    val wr = twiddleRe[k * stride]
                    val wi = twiddleIm[k * stride]
                    val a = start + k
                    val b = a + len / 2
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                }
            }
            len = len shl 1
        }
    }
}
