package io.github.aedev.flow.data.recommendation.music.nextsong

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset
import kotlin.random.Random

/** Milestone 2, A9: the next-song model learns what follows what from ordered plays, and saves and loads as it scored. */
class NextSongModelTest {
    @get:Rule val folder = TemporaryFolder()

    private fun key(song: Int) = HistoryKeys.trackKey("Album ${song / 5}", "Song $song")

    private fun artist(song: Int) = HistoryKeys.hash(HistoryKeys.artistKey("Album ${song / 5}"))

    @Test
    fun `learns album order from sessions and keeps its scores through a save`() {
        val random = Random(11)
        val plays = NextSongPlays.Builder()
        var at = 1_700_000_000_000L
        repeat(400) {
            val album = random.nextInt(12)
            for (track in 0 until 5) {
                plays.add(HistoryKeys.hash(key(album * 5 + track)), artist(album * 5 + track), at)
                at += 180_000L
            }
            at += 7_200_000L
        }
        val fit =
            NextSongTraining(
                plays.build(),
                NextSongConfig(epochs = 3, negatives = 8, maxTests = 200, zone = ZoneOffset.UTC),
            ).run { true }!!
        val net = fit.net!!
        val model = NextSongModel(fit.vocab, net, scale = 30f)
        val view = model.view(longArrayOf(HistoryKeys.hash(key(10)), HistoryKeys.hash(key(11))), longArrayOf(artist(10), artist(11)), 2)

        val file = folder.newFile("model.bin")
        val verdict =
            NextSongVerdict(2_000, fit.replay.tested, fit.replay.transitionHits, fit.replay.modelHits, on = true, trainedAtMs = 1L)
        NextSongFile.write(file, verdict, model)
        val (read, loaded) = NextSongFile.read(file)!!
        val again = loaded!!.view(longArrayOf(HistoryKeys.hash(key(10)), HistoryKeys.hash(key(11))), longArrayOf(artist(10), artist(11)), 2)

        assertThat(fit.replay.tested).isGreaterThan(0)
        assertThat(view.score(key(12))).isGreaterThan(view.score(key(3)))
        assertThat(view.score(key(12))).isGreaterThan(0.5)
        assertThat(again.score(key(12))).isEqualTo(view.score(key(12)))
        assertThat(read).isEqualTo(verdict)
    }
}
