package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Interrupted-import recovery (ULTRA-038): the journal settles deterministically —
 * fingerprints already hold the delta (discard), or the merge may be half-applied (restore).
 */
class ImportJournalTest {
    private fun printsOf(vararg listens: ImportedListen): ListenFingerprints {
        var prints = ListenFingerprints()
        listens.forEach { prints = prints.plus(listOf(it.artist.lowercase() + "|" + it.title.lowercase()), listOf(it)) }
        return prints
    }

    @Test
    fun `codec round trips delta and snapshot`() {
        val journal = ImportJournal(longArrayOf(10L, -20L, 30L), byteArrayOf(1, 2, 3, 4))

        val decoded = ImportJournalCodec.decode(ByteArrayInputStream(ImportJournalCodec.encode(journal)))

        assertThat(decoded).isEqualTo(journal)
    }

    @Test
    fun `corrupt journal reads as absent`() {
        assertThat(ImportJournalCodec.decode(ByteArrayInputStream(byteArrayOf(9, 9, 9)))).isNull()
        assertThat(ImportJournalCodec.decode(ByteArrayInputStream(ByteArray(0)))).isNull()
    }

    @Test
    fun `no journal means no recovery`() {
        assertThat(importRecovery(null, ListenFingerprints())).isEqualTo(ImportRecovery.NONE)
    }

    @Test
    fun `delta already fingerprinted means the import landed`() {
        val listen = ImportedListen(artist = "Artist", title = "Song", atMs = 1_700_000_000_000L, source = HistorySource.LASTFM)
        val key = "artist|song"
        val prints = ListenFingerprints().plus(listOf(key), listOf(listen))
        val journal = ImportJournal(longArrayOf(ListenFingerprints.of(key, listen.atMs)), byteArrayOf(1))

        assertThat(importRecovery(journal, prints)).isEqualTo(ImportRecovery.DISCARD_JOURNAL)
    }

    @Test
    fun `delta not fingerprinted means the merge may be half-applied`() {
        val listen = ImportedListen(artist = "Artist", title = "Song", atMs = 1_700_000_000_000L, source = HistorySource.LASTFM)
        val journal = ImportJournal(longArrayOf(ListenFingerprints.of("artist|song", listen.atMs)), byteArrayOf(1))

        assertThat(importRecovery(journal, ListenFingerprints())).isEqualTo(ImportRecovery.RESTORE_SNAPSHOT)
        assertThat(printsOf(listen)).isNotNull()
    }
}
