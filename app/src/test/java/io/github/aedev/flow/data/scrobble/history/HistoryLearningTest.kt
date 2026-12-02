package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.MusicBrainImport
import io.github.aedev.flow.data.recommendation.music.OwnTrackPlays
import org.junit.Test

class HistoryLearningTest {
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
    fun `keys agree on what Last fm and YouTube Music both call the song`() {
        assertThat(HistoryKeys.titleKey("Airbag - Remastered 2009", "Radiohead")).isEqualTo("airbag")
        assertThat(HistoryKeys.titleKey("Radiohead - Airbag (Official Audio)", "Radiohead")).isEqualTo("airbag")
        assertThat(
            HistoryKeys.trackKey("Lil Nas X;Cardi B", "Rodeo"),
        ).isEqualTo(HistoryKeys.trackKey("Lil Nas X feat. Cardi B", "Rodeo (feat. Cardi B)"))
        assertThat(HistoryKeys.artistKey("Tyler, The Creator")).isEqualTo("tyler, the creator")
        assertThat(HistoryKeys.artistKey("Clams Casino - Topic")).isEqualTo("clams casino")
    }

    @Test
    fun `the same play twice, a broken date and an earlier import are left out`() {
        val first = listen("A", "Song", 0)
        val history = dedupe(listOf(first, listen("A", "Song", 1), listen("A", "Song", 5), first.copy(atMs = now + 1)))

        assertThat(history.listens.map { it.atMs }).containsExactly(first.atMs, start + 5 * 60_000L).inOrder()
        assertThat(history.known).isEqualTo(1)
        assertThat(history.badDates).isEqualTo(1)

        val prints = ListenFingerprints().plus(history.keys, history.listens)
        val again = dedupe(listOf(first, listen("A", "Song - Remastered", 5), listen("A", "Other", 9)), prints)
        assertThat(again.listens.map { it.title }).containsExactly("Other")
        assertThat(prints.importedPlays).isEqualTo(2)
    }

    @Test
    fun `plays Flow counted itself are left out, by video or by name, within ten minutes`() {
        val own =
            HistoryLearning.ownPlays(
                listOf(
                    OwnTrackPlays("vid", "A - Song (Official Video)", "A - Topic", longArrayOf(start + 4 * 60_000L)),
                    OwnTrackPlays("v2", "", "", longArrayOf(start + 60 * 60_000L)),
                ),
                HistoryKeyCache(),
            )
        val history = dedupe(listOf(listen("A", "Song", 0), listen("A", "Song", 30), listen("B", "Other", 61, videoId = "v2")), own = own)

        assertThat(history.listens.map { it.atMs }).containsExactly(start + 30 * 60_000L)
        assertThat(history.known).isEqualTo(2)
    }

    @Test
    fun `the most played songs are searched first, then loved songs not among them`() {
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
    }

    @Test
    fun `a song found under another title is not taken, and a found artist id rekeys the import`() {
        val candidates =
            listOf(SongCandidate("A feat. B", "Hit - Remastered", 2, listOf(start)), SongCandidate("A", "Deep cut", 1, listOf(start)))
        val found =
            listOf(
                FoundSong("vid1", "Hit (feat. B)", "UCartist", "A", "thumb"),
                FoundSong("vid2", "Some other song", "UCartist", "A", "thumb"),
            )

        val tracks = HistoryLearning.tracks(candidates, found)

        assertThat(tracks.map { it.trackId to it.artistKey }).containsExactly("vid1" to "UCartist")
        val brain = MusicBrainImport.replay(HistoryLearning.plays(dedupe(listOf(listen("A feat. B", "Hit", 0)))), now)
        assertThat(HistoryLearning.artistCandidates(brain)).containsExactly("A")
        MusicBrainImport.rekeyArtist(brain, HistoryLearning.engineArtistKey("A", null), "UCartist", "A")
        assertThat(HistoryLearning.artistCandidates(brain)).isEmpty()
    }
}
