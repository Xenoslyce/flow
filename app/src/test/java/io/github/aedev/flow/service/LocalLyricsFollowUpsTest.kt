package io.github.aedev.flow.service

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalLyricsFollowUpsTest {
    private fun fetchAheadAllowed(
        nextId: String? = "local_7",
        nextHasNames: Boolean = true,
        nextHasEmbeddedLyrics: Boolean = false,
        online: Boolean = true,
        dataSaving: Boolean = false,
        playingElsewhere: Boolean = false,
    ) = shouldFetchLyricsAhead(
        "current",
        nextId,
        nextHasNames,
        nextHasEmbeddedLyrics,
        online,
        dataSaving,
        playingElsewhere,
    )

    private fun automaticDecision(
        hasEmbeddedLyrics: Boolean = false,
        hasNames: Boolean = true,
        online: Boolean = true,
        dataSaving: Boolean = false,
        onDemand: Boolean = false,
        showsLines: Boolean = true,
    ) = SessionLyricsLoadPolicy.decide(
        isLocal = true,
        hasEmbeddedLyrics = hasEmbeddedLyrics,
        hasNames = hasNames,
        online = online,
        dataSaving = dataSaving,
        onDemand = onDemand,
        showsLines = showsLines,
    )

    @Test
    fun `a local file with names and no lyrics of its own is fetched ahead`() {
        assertThat(fetchAheadAllowed()).isTrue()
    }

    @Test
    fun `a local file with lyrics of its own is not fetched ahead`() {
        assertThat(fetchAheadAllowed(nextHasEmbeddedLyrics = true)).isFalse()
    }

    @Test
    fun `a local file is not fetched ahead offline, data saving, unnamed or playing elsewhere`() {
        assertThat(fetchAheadAllowed(online = false)).isFalse()
        assertThat(fetchAheadAllowed(dataSaving = true)).isFalse()
        assertThat(fetchAheadAllowed(nextHasNames = false)).isFalse()
        assertThat(fetchAheadAllowed(playingElsewhere = true)).isFalse()
        assertThat(fetchAheadAllowed(nextId = null)).isFalse()
        assertThat(fetchAheadAllowed(nextId = "")).isFalse()
    }

    @Test
    fun `a streamed song is still fetched ahead on the old terms`() {
        assertThat(fetchAheadAllowed(nextId = "next")).isTrue()
        assertThat(fetchAheadAllowed(nextId = "next", nextHasEmbeddedLyrics = true)).isTrue()
        assertThat(fetchAheadAllowed(nextId = "next", online = false)).isFalse()
        assertThat(fetchAheadAllowed(nextId = "next", dataSaving = true)).isFalse()
        assertThat(fetchAheadAllowed(nextId = "next", nextHasNames = false)).isFalse()
        assertThat(fetchAheadAllowed(nextId = "next", playingElsewhere = true)).isFalse()
    }

    @Test
    fun `an automatic load searches a local file the way the session load does`() {
        assertThat(automaticDecision()).isEqualTo(SessionLyricsLoadDecision.Search)
        assertThat(fetchAheadAllowed()).isTrue()
    }

    @Test
    fun `an automatic load waits when on demand keeps its lines hidden`() {
        assertThat(automaticDecision(onDemand = true, showsLines = false))
            .isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(automaticDecision(onDemand = true, showsLines = true))
            .isEqualTo(SessionLyricsLoadDecision.Search)
    }

    @Test
    fun `an automatic load keeps a local file's own lyrics and waits for names and network`() {
        assertThat(automaticDecision(hasEmbeddedLyrics = true))
            .isEqualTo(SessionLyricsLoadDecision.EmbeddedOnly)
        assertThat(automaticDecision(hasNames = false)).isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(automaticDecision(online = false)).isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(automaticDecision(dataSaving = true)).isEqualTo(SessionLyricsLoadDecision.None)
    }
}
