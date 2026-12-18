package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Pure ledger conversions (ULTRA-044): rows round-trip, fingerprints rebuild from survivors. */
class ImportedListenLedgerTest {
    private val listen = ImportedListen("Artist", "Song", atMs = 1_700_000_000_000L, source = HistorySource.LASTFM)
    private val like = ImportedLike("Artist", "Liked", atMs = 1_700_000_100_000L, source = HistorySource.YOUTUBE_MUSIC, videoId = "vid1")

    @Test
    fun `rows round trip listens and likes`() {
        val rows = ImportedListenLedger.listenRows("b1", listOf(listen)) + ImportedListenLedger.likeRows("b1", listOf(like))

        assertThat(ImportedListenLedger.listensOf(rows)).containsExactly(listen)
        assertThat(ImportedListenLedger.likesOf(rows)).containsExactly(like)
        assertThat(rows.single { it.kind == "LIKE" }.videoId).isEqualTo("vid1")
    }

    @Test
    fun `native rows never enter rebuilt fingerprints`() {
        val rows =
            ImportedListenLedger.listenRows("b1", listOf(listen)) +
                listOf(
                    io.github.aedev.flow.data.local.entity.ImportedListenEntity(
                        batchId = "native",
                        source = "NATIVE",
                        kind = "LISTEN",
                        artist = "Native Artist",
                        title = "Native Song",
                        atMs = listen.atMs,
                    ),
                )

        val prints = ImportedListenLedger.fingerprintsOf(rows)

        assertThat(prints.importedPlays).isEqualTo(1)
    }

    @Test
    fun `fingerprints rebuild contain the surviving listens only`() {
        val rows = ImportedListenLedger.listenRows("b1", listOf(listen))
        val prints = ImportedListenLedger.fingerprintsOf(rows)

        assertThat(prints.containsHash(ImportedListenLedger.fingerprintsOf(rows).prints.single())).isTrue()
        assertThat(prints.importedPlays).isEqualTo(1)
        assertThat(ImportedListenLedger.fingerprintsOf(emptyList()).size).isEqualTo(0)
    }

    @Test
    fun `unknown source names fall back without crashing`() {
        val rows = ImportedListenLedger.listenRows("b1", listOf(listen)).map { it.copy(source = "WHATEVER") }

        assertThat(ImportedListenLedger.listensOf(rows).single().source).isEqualTo(HistorySource.LASTFM)
    }
}
