package io.github.aedev.flow.data.recommendation.meaning

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.sqrt

/**
 * Fork (Milestone 2): the meaning model. A text's meaning is the average of its word pieces' vectors, scaled to length
 * one, exactly as Model2Vec computes it (checked against its own output to within 0.0000001). The vectors stay in the
 * file, mapped, not copied into memory.
 */
internal class MeaningModel(
    private val rows: FloatBuffer,
    val dim: Int,
    private val tokenizer: MeaningTokenizer,
) {
    /** The meaning of [text], length one; null when it has no word the model knows. */
    fun embed(text: String): FloatArray? {
        val ids = tokenizer.ids(text)
        val count = minOf(ids.size, MAX_PIECES)
        if (count == 0) return null
        val sum = FloatArray(dim)
        for (i in 0 until count) {
            val at = ids[i] * dim
            for (d in 0 until dim) sum[d] += rows.get(at + d)
        }
        var norm = 0f
        for (d in 0 until dim) {
            sum[d] /= count
            norm += sum[d] * sum[d]
        }
        norm = sqrt(norm)
        if (norm == 0f) return null
        for (d in 0 until dim) sum[d] /= norm
        return sum
    }

    companion object {
        /** Model2Vec's own limit: pieces past this are left out. */
        const val MAX_PIECES = 512
        private const val HEADER_LENGTH_BYTES = 8

        fun read(
            model: File,
            tokenizer: File,
        ): MeaningModel {
            val vocab =
                Json
                    .parseToJsonElement(tokenizer.readText())
                    .jsonObject
                    .getValue("model")
                    .jsonObject
                    .getValue("vocab")
                    .jsonObject
                    .mapValues { it.value.jsonPrimitive.int }
            RandomAccessFile(model, "r").use { raf ->
                val channel = raf.channel
                val length =
                    channel
                        .map(FileChannel.MapMode.READ_ONLY, 0, HEADER_LENGTH_BYTES.toLong())
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .long
                val headerBytes = ByteArray(length.toInt())
                raf.seek(HEADER_LENGTH_BYTES.toLong())
                raf.readFully(headerBytes)
                val tensor =
                    Json
                        .parseToJsonElement(String(headerBytes))
                        .jsonObject
                        .getValue("embeddings")
                        .jsonObject
                if (tensor.getValue("dtype").jsonPrimitive.content != "F32") throw IOException("meaning model is not F32")
                val shape = tensor.getValue("shape").jsonArray.map { it.jsonPrimitive.int }
                val (start, end) = tensor.getValue("data_offsets").jsonArray.map { it.jsonPrimitive.long }
                val dataStart = HEADER_LENGTH_BYTES + length + start
                if (end - start != shape[0].toLong() * shape[1] * Float.SIZE_BYTES) throw IOException("meaning model size mismatch")
                val rows = channel.map(FileChannel.MapMode.READ_ONLY, dataStart, end - start).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                return MeaningModel(rows, shape[1], MeaningTokenizer(vocab))
            }
        }
    }
}
