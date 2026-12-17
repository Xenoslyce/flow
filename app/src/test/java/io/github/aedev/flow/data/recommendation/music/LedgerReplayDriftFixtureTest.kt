package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.history.LEDGER_DESTRUCTIVE_REMOVAL_ENABLED
import org.junit.Test
import java.util.Locale

/**
 * ULTRA-044 golden drift fixture (Astra §3): live imports merge a detached import brain via
 * MusicBrainImport.mergeInto, while the held ledger replay books stored listens as native
 * signals. Until the generation writer replays the same import reducer, these snapshots differ —
 * which is why destructive batch removal stays gated off (LEDGER_DESTRUCTIVE_REMOVAL_ENABLED).
 */
class LedgerReplayDriftFixtureTest {
    private val now = 1_800_000_000_000L

    // Older than the 90-day full-weight window so live merge's age weighting shows up.
    private val oldListenAt = now - 500L * 86_400_000L

    private fun liveImportMerge(
        base: MusicBrain,
        plays: List<ImportedPlay>,
    ): MusicBrain {
        val imported = MusicBrainImport.replay(plays, now)
        MusicBrainImport.mergeInto(base, imported, now)
        return base
    }

    private fun nativeReplay(
        base: MusicBrain,
        atMs: Long,
        pct: Double,
    ): MusicBrain {
        val crossed = MusicBrainLearn.newlyCrossed(0.0, pct)
        val signal =
            MusicSignal(
                trackId = "t1",
                artistKey = "UCa",
                artistDisplay = "Artist",
                percentPlayed = pct,
                title = "Song",
                album = "Album",
            )
        MusicBrainLearn.applyMusicSignal(base, signal, crossed, atMs, coArtist = null)
        return base
    }

    private fun snapshot(brain: MusicBrain): String {
        val affinity = brain.artistAffinity["UCa"]
        return "plays=${brain.totalPlays};artistPlays=${affinity?.plays};" +
            "score=${"%.6f".format(Locale.US, affinity?.score ?: 0.0)};" +
            "liked=${affinity?.liked};trackPlays=${brain.trackPlays["t1"]?.size ?: 0};" +
            "rotation=${"%.6f".format(Locale.US, brain.recentRotation["UCa"] ?: 0.0)};" +
            "seen=${"UCa" in brain.seenArtists}"
    }

    @Test
    fun `live import merge and native-signal ledger replay diverge on an old listen`() {
        val play =
            ImportedPlay(
                artistKey = "UCa",
                artistDisplay = "Artist",
                atMs = oldListenAt,
                percent = 0.9,
                trackId = "t1",
                title = "Song",
            )

        val live = liveImportMerge(MusicBrain(), listOf(play))
        val replay = nativeReplay(MusicBrain(), oldListenAt, 0.9)
        println("LIVE ${snapshot(live)}")
        println("REPLAY ${snapshot(replay)}")

        assertThat(LEDGER_DESTRUCTIVE_REMOVAL_ENABLED).isFalse()
        assertThat(snapshot(replay)).isNotEqualTo(snapshot(live))
    }

    @Test
    fun `overlapping import merges and per-event native replay drift further apart`() {
        val play =
            ImportedPlay(
                artistKey = "UCa",
                artistDisplay = "Artist",
                atMs = oldListenAt,
                percent = 0.9,
                trackId = "t1",
                title = "Song",
            )
        val live = liveImportMerge(liveImportMerge(MusicBrain(), listOf(play)), listOf(play))
        val replay = nativeReplay(nativeReplay(MusicBrain(), oldListenAt, 0.9), oldListenAt + 60_000L, 0.9)
        println("OVERLAP LIVE ${snapshot(live)}")
        println("OVERLAP REPLAY ${snapshot(replay)}")

        assertThat(snapshot(replay)).isNotEqualTo(snapshot(live))
    }
}
