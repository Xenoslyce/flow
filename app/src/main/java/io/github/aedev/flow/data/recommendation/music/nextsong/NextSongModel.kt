package io.github.aedev.flow.data.recommendation.music.nextsong

import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/** A model that won its replay, ready to score: its songs and artists, its weights, the scale it won with and its songs' names. */
internal class NextSongModel(
    val vocab: NextSongVocab,
    val net: NextSongNet,
    val scale: Float,
    val names: NextSongNames? = null,
) {
    private val songContext = IntArray(net.window)
    private val artistContext = IntArray(net.window)
    private var lastSongs = LongArray(0)
    private var lastBucket = -1
    private var lastView = NextSongView.NONE

    /**
     * What the model expects after [recentSongs] and their [recentArtists] (key hashes, oldest first), at time of day
     * [bucket]; the same plays at the same time give back the same view.
     */
    @Synchronized
    fun view(
        recentSongs: LongArray,
        recentArtists: LongArray,
        bucket: Int,
    ): NextSongView {
        if (recentSongs.isEmpty()) return NextSongView.NONE
        if (bucket == lastBucket && recentSongs.contentEquals(lastSongs)) return lastView
        val count = minOf(recentSongs.size, net.window)
        var known = 0
        for (i in 0 until count) {
            val at = recentSongs.size - count + i
            songContext[i] = vocab.songs.row(recentSongs[at])
            artistContext[i] = vocab.artists.row(recentArtists[at])
            if (songContext[i] != NextSongNet.UNKNOWN || artistContext[i] != NextSongNet.UNKNOWN) known++
        }
        val view =
            if (known == 0) {
                NextSongView.NONE
            } else {
                net.encode(songContext, artistContext, 0, count, bucket)
                val chances = FloatArray(vocab.songs.size)
                val byArtist = FloatArray(vocab.artists.size)
                net.chances(chances, byArtist)
                NextSongView(vocab, chances, byArtist, scale, names)
            }
        lastSongs = recentSongs
        lastBucket = bucket
        lastView = view
        return view
    }
}

/**
 * One ranking's read of the model: a song's chance of coming next, on the transition score's 0..1 scale. A song the model
 * has no row for is read through its artist, when the model knows the artist.
 */
internal class NextSongView(
    private val vocab: NextSongVocab?,
    private val chances: FloatArray,
    private val byArtist: FloatArray,
    private val scale: Float,
    private val names: NextSongNames? = null,
) {
    fun score(songKey: String): Double {
        if (vocab == null || songKey.isEmpty()) return 0.0
        val row = vocab.songs.row(HistoryKeys.hash(songKey))
        if (row != NextSongNet.UNKNOWN) return NextSongRanks.squash(chances[row].toDouble() * scale)
        val artist = vocab.artists.row(HistoryKeys.hash(songKey.substringBefore(KEY_SEPARATOR)))
        return if (artist == NextSongNet.UNKNOWN) 0.0 else NextSongRanks.squash(byArtist[artist].toDouble() * scale)
    }

    /**
     * The model's [limit] likeliest songs that have a name, likeliest first, leaving out the ones [skip] turns down
     * (by key hash). Empty when the model kept no names.
     */
    fun top(
        limit: Int,
        skip: (Long) -> Boolean,
    ): List<NextSongPick> {
        if (vocab == null || names == null || limit <= 0) return emptyList()
        val rows = (1 until chances.size).sortedByDescending { chances[it] }
        val out = ArrayList<NextSongPick>(limit)
        for (row in rows) {
            if (out.size >= limit) break
            val key = vocab.songs.keyOf(row)
            if (skip(key)) continue
            val name = names.of(row) ?: continue
            out += NextSongPick(key, name, NextSongRanks.squash(chances[row].toDouble() * scale))
        }
        return out
    }

    companion object {
        val NONE = NextSongView(null, FloatArray(0), FloatArray(0), 0f)

        /** Where [HistoryKeys.trackKey] ends the artist. */
        private const val KEY_SEPARATOR = '\u0001'
    }
}

/** The last fit's verdict, kept with the model so a lost replay isn't retried until enough new plays arrive. */
internal data class NextSongVerdict(
    val listens: Int,
    val tested: Int,
    val transitionHits: Int,
    val modelHits: Int,
    val on: Boolean,
    val trainedAtMs: Long,
)

/** Saves and reads the model as plain numbers. A file from another layout reads as nothing, and the model retrains. */
internal object NextSongFile {
    private const val MAGIC = 0x4E534D31
    private const val VERSION = 3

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
            out.writeLong(verdict.trainedAtMs)
            out.writeBoolean(model != null)
            if (model != null) {
                val net = model.net
                out.writeFloat(model.scale)
                for (n in intArrayOf(net.dim, net.window, net.hidden)) out.writeInt(n)
                writeKeys(out, model.vocab.songs)
                writeKeys(out, model.vocab.artists)
                model.vocab.songArtist.forEach(out::writeInt)
                for (weights in net.weights) weights.forEach(out::writeFloat)
                out.writeBoolean(model.names != null)
                model.names?.write(out)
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
                val trainedAt = input.readLong()
                val hasModel = input.readBoolean()
                val model = if (hasModel) readModel(input) else null
                NextSongVerdict(counts[0], counts[1], counts[2], counts[3], on = model != null, trainedAtMs = trainedAt) to model
            }
        } catch (e: IOException) {
            null
        }
    }

    private fun writeKeys(
        out: DataOutputStream,
        keys: NextSongKeys,
    ) {
        out.writeInt(keys.sortedKeys.size)
        keys.sortedKeys.forEach(out::writeLong)
        keys.rows.forEach(out::writeInt)
    }

    private fun readKeys(input: DataInputStream): NextSongKeys {
        val size = input.readInt()
        return NextSongKeys(LongArray(size) { input.readLong() }, IntArray(size) { input.readInt() })
    }

    private fun readModel(input: DataInputStream): NextSongModel {
        val scale = input.readFloat()
        val (dim, window, hidden) = IntArray(3) { input.readInt() }
        val songs = readKeys(input)
        val artists = readKeys(input)
        val songArtist = IntArray(songs.size) { input.readInt() }
        val vocab = NextSongVocab(songs, artists, songArtist)
        val net = NextSongNet(songs.size, artists.size, songArtist, dim, window, hidden)
        for (weights in net.weights) for (i in weights.indices) weights[i] = input.readFloat()
        val names = if (input.readBoolean()) NextSongNames.read(input) else null
        return NextSongModel(vocab, net, scale, names)
    }
}
