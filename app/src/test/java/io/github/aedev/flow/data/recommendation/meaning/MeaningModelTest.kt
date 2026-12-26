package io.github.aedev.flow.data.recommendation.meaning

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fork (Milestone 2): the meaning model's tokenizer, vectors and index. Its numbers were checked against Hugging
 * Face's tokenizer (22 texts in several scripts, no difference) and Model2Vec's own output (within 0.0000005) on the
 * real potion-base-8M, which a unit test can't download; here a four-word model stands in.
 */
class MeaningModelTest {
    private val vocab = mapOf("[UNK]" to 1, "leave" to 2, "home" to 3, "##s" to 4, "party" to 5, "cafe" to 6, "!" to 7, "東" to 8)

    @Test
    fun tokenizerCutsWordsLikeBert() {
        val tokenizer = MeaningTokenizer(vocab)

        assertThat(tokenizer.ids("Leaves HOME!").toList()).containsExactly(2, 4, 3, 7).inOrder()
        assertThat(tokenizer.ids("Café 東京").toList()).containsExactly(6, 8).inOrder()
        assertThat(tokenizer.ids("zzz party").toList()).containsExactly(5)
    }

    @Test
    fun aTextMeansTheAverageOfItsPiecesScaledToOne() {
        val dir = createTempDir()
        val model = writeModel(dir)
        val meaning = MeaningModel.read(model, File(dir, "tokenizer.json").apply { writeText(tokenizerJson()) })

        val home = meaning.embed("leave home")!!
        assertThat(home[0].toDouble()).isWithin(1e-6).of(Math.sqrt(0.5))
        assertThat(home[1].toDouble()).isWithin(1e-6).of(Math.sqrt(0.5))
        assertThat(meaning.embed("zzz")).isNull()
    }

    @Test
    fun theIndexFindsTheClosestSongsAndKeepsThemOnDisk() {
        val index = MeaningIndex(2)
        index.put("a", "Leaving", "Artist", floatArrayOf(1f, 0f))
        index.put("b", "Party", "Artist", floatArrayOf(0f, 1f))
        val file = File.createTempFile("meaning", ".bin").apply { deleteOnExit() }
        index.write(file)
        val back = MeaningIndex(2).apply { read(file) }

        val hits = back.search(floatArrayOf(0.8f, 0.6f), limit = 5, floor = 0.5)
        assertThat(hits.map { it.videoId }).containsExactly("a", "b").inOrder()
        assertThat(back.search(floatArrayOf(1f, 0f), limit = 5, floor = 0.5).map { it.title }).containsExactly("Leaving")
    }

    /** A safetensors file with one F32 "embeddings" tensor of 9 rows: "leave" (2) is [1, 0], "home" (3) is [0, 1]. */
    private fun writeModel(dir: File): File {
        val rows = 9
        val dim = 2
        val values = FloatArray(rows * dim)
        values[2 * dim] = 1f
        values[3 * dim + 1] = 1f
        val header = """{"embeddings":{"dtype":"F32","shape":[$rows,$dim],"data_offsets":[0,${rows * dim * 4}]}}"""
        val bytes = ByteBuffer.allocate(8 + header.length + rows * dim * 4).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putLong(header.length.toLong())
        bytes.put(header.toByteArray())
        values.forEach(bytes::putFloat)
        return File(dir, "model.safetensors").apply { writeBytes(bytes.array()) }
    }

    private fun tokenizerJson() =
        """{"model":{"type":"WordPiece","vocab":{${vocab.entries.joinToString(",") { "\"${it.key}\":${it.value}" }}}}}"""

    private fun createTempDir(): File =
        File
            .createTempFile("meaning", "")
            .apply { delete() }
            .apply { mkdirs() }
            .apply { deleteOnExit() }
}
