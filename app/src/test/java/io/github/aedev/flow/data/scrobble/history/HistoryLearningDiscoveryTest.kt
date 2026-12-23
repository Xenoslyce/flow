package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainImport
import io.github.aedev.flow.data.recommendation.music.MusicTrackHistory
import io.github.aedev.flow.data.recommendation.music.OwnTrackPlays
import org.junit.Test

class HistoryLearningDiscoveryTest {
    private val now = 1_800_000_000_000L
    private val start = 1_700_000_000_000L

    private fun listen(
        artist: String,
        title: String,
        minutes: Long,
        videoId: String? = null,
    ) = ImportedListen(artist, title, start + minutes * 60_000L, HistorySource.LASTFM, videoId)

    private fun dedupe(
        listens: List<ImportedListen>,
        earlier: ListenFingerprints = ListenFingerprints(),
        own: OwnPlays = OwnPlays.NONE,
    ) = HistoryDedupe.dedupe(listens, earlier, own, now, HistoryKeyCache())

    @Test
    fun `song candidates carry full history alongside their stamps`() {
        val listens =
            (0 until 3).map { listen("A", "Hit", it * 10L) } + listen("B", "Once", 100) + listen("C", "Known", 200, videoId = "abc")
        val likes =
            listOf(
                ImportedLike("A", "Hit", start, HistorySource.LASTFM),
                ImportedLike("D", "Loved only", start, HistorySource.LASTFM),
            )

        val candidates = HistoryLearning.songCandidates(dedupe(listens), likes, HistoryKeyCache())

        assertThat(candidates.map { it.title to it.plays }).containsExactly("Hit" to 3, "Once" to 1, "Loved only" to 0).inOrder()
        assertThat(candidates.first().stamps).hasSize(3)
        assertThat(candidates.first().history!!.plays).isEqualTo(3)
    }

    @Test
    fun `full history summary survives the ring limit and duplicate imports add nothing`() {
        val start = 1_700_000_000_000L
        val day = 86_400_000L
        val burst =
            (0 until 6).map {
                ImportedListen("A", "Obsession", start + 10 * day + it * 120_000L, HistorySource.LASTFM, videoId = "vid")
            }
        val scattered =
            (0 until 4).map {
                ImportedListen("A", "Obsession", start + it * 40 * day, HistorySource.LASTFM, videoId = "vid")
            }
        val history = dedupe(burst + scattered)

        val known = HistoryLearning.knownTracks(history).single()
        assertThat(known.trackId).isEqualTo("vid")
        assertThat(known.stamps).hasSize(8)
        assertThat(known.history!!.plays).isEqualTo(10)
        assertThat(known.history!!.firstPlayedMs).isEqualTo(start)
        assertThat(known.history!!.lastPlayedMs).isEqualTo(start + 120 * day)
        assertThat(known.history!!.burstPlays).isEqualTo(6)
        assertThat(known.history!!.burstStartMs).isEqualTo(start + 10 * day)

        val prints = ListenFingerprints().plus(history.keys, history.listens)
        val repeated = dedupe(burst + scattered, earlier = prints)
        assertThat(repeated.listens).isEmpty()
        assertThat(HistoryLearning.knownTracks(repeated)).isEmpty()

        val merged =
            MusicBrainImport.mergeTrackHistory(
                known.history,
                MusicTrackHistory(
                    plays = 2,
                    firstPlayedMs = start + 200 * day,
                    lastPlayedMs = start + 201 * day,
                    burstPlays = 2,
                    burstStartMs = start + 200 * day,
                ),
            )
        assertThat(merged!!.plays).isEqualTo(12)
        assertThat(merged.firstPlayedMs).isEqualTo(start)
        assertThat(merged.burstPlays).isEqualTo(6)
    }

    @Test
    fun `a searched Last fm song carries its full history into the brain`() {
        val listens = (0 until 5).map { listen("A", "Old song", it * 2L) }
        val candidates = HistoryLearning.songCandidates(dedupe(listens), emptyList(), HistoryKeyCache())
        val tracks =
            HistoryLearning.tracks(
                candidates,
                listOf(FoundSong("vidOld", "Old song", "UCa", "A", "thumb")),
            )
        val brain =
            MusicBrain().also {
                MusicBrainImport.addTracks(it, tracks)
            }

        assertThat(brain.trackHistory.getValue("vidOld").plays).isEqualTo(5)
        assertThat(brain.trackHistory.getValue("vidOld").lastPlayedMs).isEqualTo(start + 8 * 60_000L)
        assertThat(brain.trackMeta.getValue("vidOld").artistKey).isEqualTo("UCa")
    }
}
