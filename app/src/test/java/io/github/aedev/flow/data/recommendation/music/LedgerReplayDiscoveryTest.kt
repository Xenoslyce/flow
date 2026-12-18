package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.history.ImportOperationPayload
import io.github.aedev.flow.data.scrobble.history.ImportStepPayload
import io.github.aedev.flow.data.scrobble.history.ImportTrackPayload
import org.junit.Test

class LedgerReplayDiscoveryTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `imported history replays and a removed batch drops both discoveries`() {
        val old = now - 120L * 86_400_000L
        val stamps = (0 until 8).map { old + it * 120_000L }
        val historyA =
            ImportTrackPayload(
                trackId = "old",
                title = "Old Obsession",
                artistKey = "UCfav",
                artistDisplay = "Favourite",
                thumbnail = "thumb",
                stamps = stamps,
                historyPlays = 12,
                historyFirstPlayedMs = old - 30L * 86_400_000L,
                historyLastPlayedMs = stamps.last(),
                historyBurstPlays = 8,
                historyBurstStartMs = stamps.first(),
            )
        val historyB =
            ImportTrackPayload(
                trackId = "other",
                title = "Other",
                artistKey = "UCfav",
                artistDisplay = "Favourite",
                thumbnail = "thumb",
                stamps = listOf(now - 86_400_000L),
                historyPlays = 1,
                historyFirstPlayedMs = now - 86_400_000L,
                historyLastPlayedMs = now - 86_400_000L,
                historyBurstPlays = 1,
                historyBurstStartMs = now - 86_400_000L,
            )
        val a =
            ImportOperationPayload(
                replayNowMs = now,
                mergeNowMs = now,
                listens = emptyList(),
                steps = listOf(ImportStepPayload(kind = ImportStepPayload.KIND_TRACKS, tracks = listOf(historyA))),
            )
        val b =
            ImportOperationPayload(
                replayNowMs = now,
                mergeNowMs = now,
                listens = emptyList(),
                steps = listOf(ImportStepPayload(kind = ImportStepPayload.KIND_TRACKS, tracks = listOf(historyB))),
            )
        assertThat(ImportOperationPayload.decode(a.encode())).isEqualTo(a)

        val both = LedgerReplay.replayImports(MusicBrain(), listOf(a, b))
        assertThat(both.trackHistory.getValue("old").plays).isEqualTo(12)
        assertThat(MusicBrainDiscovery.forgottenObsessions(both, now, 10).map { it.trackId }).containsExactly("old")

        val withoutA = LedgerReplay.replayImports(MusicBrain(), listOf(b))
        assertThat(withoutA.trackHistory).doesNotContainKey("old")
        assertThat(withoutA.trackMeta).doesNotContainKey("old")
        assertThat(MusicBrainDiscovery.forgottenObsessions(withoutA, now, 10)).isEmpty()
        assertThat(MusicBrainDiscovery.surprisePick(withoutA, now, emptySet(), kotlin.random.Random(1))).isEqualTo("other")
    }
}
