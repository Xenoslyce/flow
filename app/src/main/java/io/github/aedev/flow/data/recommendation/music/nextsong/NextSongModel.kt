package io.github.aedev.flow.data.recommendation.music.nextsong

import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/** A model that won its replay, ready to score: its songs, its weights and the scale it won with. */
internal class NextSongModel(
    val vocab: NextSongVocab,
    val net: NextSongNet,
    val scale: Float,
) {
    private val context = IntArray(net.window)
    private var lastRecent = LongArray(0)
    private var lastView = NextSongView.NONE

    /** What the model expects after [recent], song keys oldest first; the same plays give back the same view. */
    @Synchronized
    fun view(recent: LongArray): NextSongView {
        if (recent.isEmpty()) return NextSongView.NONE
        if (recent.contentEquals(lastRecent)) return lastView
        val count = minOf(recent.size, net.window)
        var known = 0
        for (i in 0 until count) {
            context[i] = vocab.row(recent[recent.size - count + i])
            if (context[i] != NextSongNet.UNKNOWN) known++
        }
        val view =
            if (known == 0) {
                NextSongView.NONE
            } else {
                net.encode(context, 0, count)
                NextSongView(vocab, FloatArray(vocab.songs).also(net::chances), scale)
            }
        lastRecent = recent
        lastView = view
        return view
    }
}

/** One ranking's read of the model: a song's chance of coming next, on the transition score's 0..1 scale. */
internal class NextSongView(
    private val vocab: NextSongVocab?,
    private val chances: FloatArray,
    private val scale: Float,
) {
    fun score(songKey: String): Double {
        if (vocab == null || songKey.isEmpty()) return 0.0
        val row = vocab.row(HistoryKeys.hash(songKey))
        return if (row == NextSongNet.UNKNOWN) 0.0 else NextSongRanks.squash(chances[row].toDouble() * scale)
    }

    companion object {
        val NONE = NextSongView(null, FloatArray(0), 0f)
    }
}

/** The last fit's verdict, kept with the model so a lost replay isn't retried until enough new plays arrive. */
internal data class NextSongVerdict(
    val listens: Int,
    val tested: Int,
    val transitionHits: Int,
    val modelHits: Int,
    val on: Boolean,
)

/** Saves and reads the model as plain numbers. A file from another layout reads as nothing, and the model retrains. */
internal object NextSongFile {
    private const val MAGIC = 0x4E534D31
    private const val VERSION = 1

    fun write(
        file: File,
        verdict: NextSongVerdict,
        model: NextSongModel?,
    ) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(verdict.listens)
            out.writeInt(verdict.tested)
            out.writeInt(verdict.transitionHits)
            out.writeInt(verdict.modelHits)
            out.writeBoolean(model != null)
            if (model != null) {
                val net = model.net
                out.writeFloat(model.scale)
                for (n in intArrayOf(net.songs, net.dim, net.window, net.hidden, model.vocab.sortedKeys.size)) out.writeInt(n)
                model.vocab.sortedKeys.forEach(out::writeLong)
                model.vocab.rows.forEach(out::writeInt)
                for (weights in net.weights) weights.forEach(out::writeFloat)
            }
        }
        if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}")
    }

    fun read(file: File): Pair<NextSongVerdict, NextSongModel?>? {
        if (!file.exists()) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return null
                val counts = IntArray(4) { input.readInt() }
                val hasModel = input.readBoolean()
                val model = if (hasModel) readModel(input) else null
                NextSongVerdict(counts[0], counts[1], counts[2], counts[3], on = model != null) to model
            }
        } catch (e: IOException) {
            null
        }
    }

    private fun readModel(input: DataInputStream): NextSongModel {
        val scale = input.readFloat()
        val (songs, dim, window, hidden, keys) = IntArray(5) { input.readInt() }
        val vocab = NextSongVocab(LongArray(keys) { input.readLong() }, IntArray(keys) { input.readInt() })
        val net = NextSongNet(songs, dim, window, hidden)
        for (weights in net.weights) for (i in weights.indices) weights[i] = input.readFloat()
        return NextSongModel(vocab, net, scale)
    }
}
