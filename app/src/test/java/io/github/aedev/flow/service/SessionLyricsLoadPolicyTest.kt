package io.github.aedev.flow.service

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SessionLyricsLoadPolicyTest {
    @Test
    fun `a device file with embedded lyrics shows only them, network or not`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = true,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.EmbeddedOnly)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = true,
                hasNames = false,
                online = false,
                dataSaving = true,
                onDemand = true,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.EmbeddedOnly)
    }

    @Test
    fun `with lock screen lyrics off a device file does nothing, as before`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = true,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = false,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
    }

    @Test
    fun `a device file without embedded lyrics is searched by its tags`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
    }

    @Test
    fun `on demand a device file is searched only while its lines show`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = true,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = true,
                showsLines = false,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
    }

    @Test
    fun `a device file without tags is not searched`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = false,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
    }

    @Test
    fun `a device file is not searched offline or while data is being saved`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = false,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = true,
                onDemand = false,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
    }

    @Test
    fun `a streamed song keeps today's behavior, network rules included`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = false,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = false,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = false,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = true,
                showsLines = false,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = false,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = true,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = false,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = false,
                dataSaving = true,
                onDemand = false,
                showsLines = false,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
    }

    @Test
    fun `a streamed song without names is never searched`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = false,
                hasEmbeddedLyrics = false,
                hasNames = false,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
    }

    @Test
    fun `a manual refresh searches a device file with no lyrics of its own, on demand or not`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = true,
                showsLines = true,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
    }

    @Test
    fun `a manual refresh keeps a device file's own lyrics`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = true,
                hasNames = true,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.EmbeddedOnly)
    }

    @Test
    fun `a manual refresh still waits for names and a network that is not being saved`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = false,
                online = true,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = false,
                dataSaving = false,
                onDemand = false,
                showsLines = true,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = true,
                hasEmbeddedLyrics = false,
                hasNames = true,
                online = true,
                dataSaving = true,
                onDemand = false,
                showsLines = true,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.None)
    }

    @Test
    fun `a manual refresh on a streamed song searches, as its screen already does`() {
        assertThat(
            SessionLyricsLoadPolicy.decide(
                isLocal = false,
                hasEmbeddedLyrics = false,
                hasNames = false,
                online = false,
                dataSaving = true,
                onDemand = true,
                showsLines = false,
                manualRefresh = true,
            ),
        ).isEqualTo(SessionLyricsLoadDecision.Search)
    }
}
