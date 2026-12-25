package io.github.aedev.flow.data.recommendation.music.nextsong

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** A song as the ledger last named it: its artist, its title and, when one was ever played or matched, its YouTube id. */
internal data class NextSongName(
    val artist: String,
    val title: String,
    val videoId: String?,
)

/** One of the model's likeliest songs, with its name and its chance on the transition score's 0..1 scale. */
internal data class NextSongPick(
    val key: Long,
    val name: NextSongName,
    val odds: Double,
)

/**
 * Fork (Milestone 2, A9): the names of the model's songs, row by row, packed into one byte array so thirty thousand of
 * them stay small. Radio reads them to play a song the model expects that Flow only knows from your history.
 */
internal class NextSongNames(
    private val packed: ByteArray,
    private val starts: IntArray,
) {
    /** The name of model row [row]; null for the unknown row and for a song the ledger never named. */
    fun of(row: Int): NextSongName? {
        if (row <= 0 || row + 1 >= starts.size || starts[row] == starts[row + 1]) return null
        val parts = String(packed, starts[row], starts[row + 1] - starts[row], Charsets.UTF_8).split(SEPARATOR)
        if (parts.size != 3) return null
        return NextSongName(parts[0], parts[1], parts[2].ifEmpty { null })
    }

    fun write(out: DataOutputStream) {
        out.writeInt(packed.size)
        out.write(packed)
        out.writeInt(starts.size)
        starts.forEach(out::writeInt)
    }

    companion object {
        private const val SEPARATOR = '\u0001'

        /** The names of [songs]' rows, taken from [names] by key. */
        fun of(
            songs: NextSongKeys,
            names: Map<Long, NextSongName>,
        ): NextSongNames {
            val bytes = ByteArrayOutputStream()
            val starts = IntArray(songs.size + 1)
            for (row in 0 until songs.size) {
                starts[row] = bytes.size()
                val name = if (row == NextSongNet.UNKNOWN) null else names[songs.keyOf(row)]
                if (name != null && SEPARATOR !in name.artist && SEPARATOR !in name.title) {
                    bytes.write("${name.artist}$SEPARATOR${name.title}$SEPARATOR${name.videoId.orEmpty()}".toByteArray(Charsets.UTF_8))
                }
            }
            starts[songs.size] = bytes.size()
            return NextSongNames(bytes.toByteArray(), starts)
        }

        fun read(input: DataInputStream): NextSongNames {
            val packed = ByteArray(input.readInt()).also(input::readFully)
            return NextSongNames(packed, IntArray(input.readInt()) { input.readInt() })
        }
    }
}
