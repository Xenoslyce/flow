package io.github.aedev.flow.data.recommendation.music.mood

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Fork (Milestone 2): YAMNet itself, a MobileNet v1 that names 521 kinds of sound, among them 60 music genres and
 * 6 moods, from a 0.96 s log-mel patch. Read from Google's weights with batch norm folded in, run on the CPU in plain
 * Kotlin, so no machine-learning library ships with the app. It matches Google's TensorFlow model to within 0.00001.
 */
internal class MoodNet private constructor(
    private val layers: List<Layer>,
    /** The classifier, class by class: [CLASSES] rows of [EMBEDDING] weights. */
    private val classifier: FloatArray,
    private val classBias: FloatArray,
) {
    private class Layer(
        val stride: Int,
        val channels: Int,
        val filters: Int,
        /** 3x3 kernel as [row][column][channel]: the first layer's per output, the others' per channel. */
        val kernel: FloatArray,
        val kernelBias: FloatArray,
        /** 1x1 kernel as [output][input]; empty for the first layer. */
        val pointwise: FloatArray,
        val pointwiseBias: FloatArray,
    )

    /** The scores (0..1) of the classes in [classes] for one patch of [MoodFeatures.PATCH_FRAMES] x [MoodFeatures.BANDS]. */
    fun scores(
        patch: FloatArray,
        classes: IntArray,
    ): FloatArray = classify(embed(patch), classes)

    /** Fork: the patch's [EMBEDDING] numbers, YAMNet's own sound fingerprint, which its classes are read from. */
    fun embed(patch: FloatArray): FloatArray {
        var x = patch
        var height = MoodFeatures.PATCH_FRAMES
        var width = MoodFeatures.BANDS
        var channels = 1
        for (layer in layers) {
            val first = layer.pointwise.isEmpty()
            val outHeight = (height + layer.stride - 1) / layer.stride
            val outWidth = (width + layer.stride - 1) / layer.stride
            val depth = if (first) layer.filters else channels
            val spatial = FloatArray(outHeight * outWidth * depth)
            val padTop = maxOf((outHeight - 1) * layer.stride + KERNEL - height, 0) / 2
            val padLeft = maxOf((outWidth - 1) * layer.stride + KERNEL - width, 0) / 2
            for (oy in 0 until outHeight) {
                for (ox in 0 until outWidth) {
                    val out = (oy * outWidth + ox) * depth
                    layer.kernelBias.copyInto(spatial, out)
                    for (ky in 0 until KERNEL) {
                        val iy = oy * layer.stride + ky - padTop
                        if (iy < 0 || iy >= height) continue
                        for (kx in 0 until KERNEL) {
                            val ix = ox * layer.stride + kx - padLeft
                            if (ix < 0 || ix >= width) continue
                            val k = (ky * KERNEL + kx) * depth
                            if (first) {
                                val v = x[iy * width + ix]
                                for (c in 0 until depth) spatial[out + c] += v * layer.kernel[k + c]
                            } else {
                                val at = (iy * width + ix) * channels
                                for (c in 0 until depth) spatial[out + c] += x[at + c] * layer.kernel[k + c]
                            }
                        }
                    }
                    for (c in 0 until depth) if (spatial[out + c] < 0f) spatial[out + c] = 0f
                }
            }
            x =
                if (first) {
                    spatial
                } else {
                    val positions = outHeight * outWidth
                    val mixed = FloatArray(positions * layer.filters)
                    for (p in 0 until positions) {
                        val at = p * channels
                        for (o in 0 until layer.filters) {
                            var sum = layer.pointwiseBias[o]
                            val w = o * channels
                            for (c in 0 until channels) sum += spatial[at + c] * layer.pointwise[w + c]
                            mixed[p * layer.filters + o] = if (sum > 0f) sum else 0f
                        }
                    }
                    mixed
                }
            height = outHeight
            width = outWidth
            channels = layer.filters
        }
        val positions = height * width
        val embedding = FloatArray(channels)
        for (p in 0 until positions) for (c in 0 until channels) embedding[c] += x[p * channels + c]
        for (c in 0 until channels) embedding[c] /= positions
        return embedding
    }

    /** The scores (0..1) of [classes] read from an [embed]ding, or from several averaged. */
    fun classify(
        embedding: FloatArray,
        classes: IntArray,
    ): FloatArray =
        FloatArray(classes.size) { i ->
            val row = classes[i] * EMBEDDING
            var sum = classBias[classes[i]]
            for (c in 0 until EMBEDDING) sum += embedding[c] * classifier[row + c]
            (1.0 / (1.0 + exp(-sum.toDouble()))).toFloat()
        }

    companion object {
        const val CLASSES = 521
        const val EMBEDDING = 1024
        private const val KERNEL = 3
        private const val EPSILON = 1e-4f
        private val STRIDES = intArrayOf(2, 1, 2, 1, 2, 1, 2, 1, 1, 1, 1, 1, 2, 1)
        private val FILTERS = intArrayOf(32, 64, 128, 128, 256, 256, 512, 512, 512, 512, 512, 512, 1024, 1024)

        /** The model from Google's yamnet.h5, already checked against [MoodFile.SHA256]. */
        fun read(file: File): MoodNet {
            if (file.length() != MoodFile.SIZE) throw IOException("mood model is ${file.length()} bytes, not ${MoodFile.SIZE}")
            RandomAccessFile(file, "r").use { raf ->
                val map = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()).order(ByteOrder.LITTLE_ENDIAN)
                var next = 0
                return build { size ->
                    val at = MoodFile.OFFSETS[next++].toInt()
                    FloatArray(size) { map.getFloat(at + it * Float.SIZE_BYTES) }
                }
            }
        }

        /** The model from its 110 arrays in the file's shapes, handed over one by one in [MoodFile.OFFSETS]' order. */
        internal fun build(array: (size: Int) -> FloatArray): MoodNet {
            /** Beta, mean and variance; gives back each channel's scale, and [bias] gets its shift. */
            fun batchNorm(
                size: Int,
                bias: FloatArray,
            ): FloatArray {
                val beta = array(size)
                val mean = array(size)
                val variance = array(size)
                return FloatArray(size) { c ->
                    val scale = 1f / sqrt(variance[c] + EPSILON)
                    bias[c] = beta[c] - mean[c] * scale
                    scale
                }
            }

            var channels = 1
            val layers =
                FILTERS.indices.map { i ->
                    val filters = FILTERS[i]
                    if (i == 0) {
                        val kernel = array(KERNEL * KERNEL * filters)
                        val bias = FloatArray(filters)
                        val scale = batchNorm(filters, bias)
                        for (k in kernel.indices) kernel[k] *= scale[k % filters]
                        channels = filters
                        Layer(STRIDES[i], 1, filters, kernel, bias, FloatArray(0), FloatArray(0))
                    } else {
                        val depthwise = array(KERNEL * KERNEL * channels)
                        val depthwiseBias = FloatArray(channels)
                        val depthwiseScale = batchNorm(channels, depthwiseBias)
                        for (k in depthwise.indices) depthwise[k] *= depthwiseScale[k % channels]
                        val stored = array(channels * filters)
                        val pointwiseBias = FloatArray(filters)
                        val pointwiseScale = batchNorm(filters, pointwiseBias)
                        val pointwise = FloatArray(channels * filters)
                        for (c in 0 until channels) {
                            for (o in 0 until filters) pointwise[o * channels + c] = stored[c * filters + o] * pointwiseScale[o]
                        }
                        Layer(STRIDES[i], channels, filters, depthwise, depthwiseBias, pointwise, pointwiseBias).also { channels = filters }
                    }
                }
            val stored = array(EMBEDDING * CLASSES)
            val classifier = FloatArray(EMBEDDING * CLASSES)
            for (c in 0 until EMBEDDING) for (k in 0 until CLASSES) classifier[k * EMBEDDING + c] = stored[c * CLASSES + k]
            return MoodNet(layers, classifier, array(CLASSES))
        }
    }
}
