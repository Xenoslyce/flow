package io.github.aedev.flow.data.recommendation.music.nextsong

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** Fork (Milestone 2, A9): the model keeps its songs' names, so radio can play songs Flow only knows from your history. */
class NextSongNamesTest {
    private val songs = NextSongKeys(longArrayOf(10L, 20L, 30L), intArrayOf(2, 1, 3))
    private val sophie = NextSongName("SOPHIE", "Faceshopping", "abcdefghijk")
    private val yayayi = NextSongName("YAYAYI", "Some Song", null)
    private val names = NextSongNames.of(songs, mapOf(10L to sophie, 20L to yayayi))

    @Test
    fun namesReadBackRowByRow() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { names.write(it) }
        val back = NextSongNames.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))

        assertThat(back.of(2)).isEqualTo(sophie)
        assertThat(back.of(1)).isEqualTo(yayayi)
        assertThat(back.of(3)).isNull()
        assertThat(back.of(NextSongNet.UNKNOWN)).isNull()
    }

    @Test
    fun topPicksSkipUnnamedSongsAndTheOnesTurnedDown() {
        val vocab = NextSongVocab(songs, NextSongKeys(LongArray(0), IntArray(0)), IntArray(songs.size))
        val view = NextSongView(vocab, floatArrayOf(0f, 0.2f, 0.5f, 0.9f), FloatArray(1), 1f, names)

        assertThat(view.top(5) { false }.map { it.key }).containsExactly(10L, 20L).inOrder()
        assertThat(view.top(5) { it == 10L }.map { it.name }).containsExactly(yayayi)
        assertThat(view.top(1) { false }.single().odds).isGreaterThan(0.0)
    }

    @Test
    fun aSavedModelKeepsItsNames() {
        val vocab = NextSongVocab(songs, NextSongKeys(LongArray(0), IntArray(0)), IntArray(songs.size))
        val model = NextSongModel(vocab, NextSongNet(songs.size, 1, IntArray(songs.size)), 2f, names)
        val file = File.createTempFile("next-song", ".bin").apply { deleteOnExit() }

        NextSongFile.write(file, NextSongVerdict(1_000, 300, 10, 12, on = true, trainedAtMs = 5L), model)
        val back = NextSongFile.read(file)?.second

        assertThat(back?.names?.of(2)).isEqualTo(sophie)
    }
}
