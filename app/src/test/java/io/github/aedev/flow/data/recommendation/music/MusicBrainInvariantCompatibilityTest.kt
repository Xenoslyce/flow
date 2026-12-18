package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.aedev.flow.data.scrobble.history.ImportOperationPayload
import io.github.aedev.flow.data.scrobble.history.ImportStepPayload
import io.github.aedev.flow.data.scrobble.history.ImportTrackPayload
import org.junit.Test
import kotlin.random.Random

class MusicBrainInvariantCompatibilityTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun meta(title: String) = MusicTrackMeta(title, "Artist", "UCfav", "thumb")

    private fun history(
        plays: Int,
        lastPlayedMs: Long,
    ) = MusicTrackHistory(
        plays = plays,
        firstPlayedMs = if (lastPlayedMs > 0L) lastPlayedMs - 30 * day else 0L,
        lastPlayedMs = lastPlayedMs,
        burstPlays = minOf(plays, 4),
        burstStartMs = if (lastPlayedMs > 0L) lastPlayedMs - day else 0L,
    )

    private fun assertDiagnosticInvariant(brain: MusicBrain) {
        assertThat(brain.trackPlays.keys).containsAtLeastElementsIn(brain.trackMeta.keys)
        brain.trackPlays.forEach { (id, ring) ->
            assertWithMessage("trackPlays[$id] must not be empty").that(ring).isNotEmpty()
        }
        // Mirrors the diagnostic's newest-play read; empty rings used to crash here.
        assertThat(brain.trackPlays.values.maxOfOrNull { it.maxOrNull() ?: 0L } ?: 0L).isAtLeast(0L)
    }

    @Test
    fun `addTracks keeps history without inventing rings or metadata for undated entries`() {
        val brain = MusicBrain()
        val undated =
            ImportedTrack(
                trackId = "undated",
                title = "Undated",
                artistKey = "UCfav",
                artistDisplay = "Artist",
                thumbnail = "thumb",
                stamps = emptyList(),
                history =
                    MusicTrackHistory(
                        plays = 5,
                        firstPlayedMs = 0L,
                        lastPlayedMs = 0L,
                        burstPlays = 0,
                        burstStartMs = 0L,
                    ),
            )
        val stamps = listOf(now - 90 * day, now - 80 * day)
        val datedHistory =
            MusicTrackHistory(
                plays = 12,
                firstPlayedMs = now - 120 * day,
                lastPlayedMs = stamps.last(),
                burstPlays = 7,
                burstStartMs = stamps.first(),
            )
        val dated = ImportedTrack("dated", "Dated", "UCfav", "Artist", "thumb", stamps, datedHistory)
        val missing = ImportedTrack("missing", "Missing", "UCfav", "Artist", "thumb", emptyList(), null)

        MusicBrainImport.addTracks(brain, listOf(undated, dated, missing))

        assertThat(brain.trackPlays).doesNotContainKey("undated")
        assertThat(brain.trackMeta).doesNotContainKey("undated")
        assertThat(brain.trackPlays).doesNotContainKey("missing")
        assertThat(brain.trackMeta).doesNotContainKey("missing")
        assertThat(brain.trackHistory).doesNotContainKey("missing")
        assertThat(brain.trackHistory.getValue("undated").plays).isEqualTo(5)
        assertThat(brain.trackHistory.getValue("undated").lastPlayedMs).isEqualTo(0L)
        assertThat(brain.trackPlays.getValue("dated")).containsExactlyElementsIn(stamps).inOrder()
        assertThat(brain.trackHistory.getValue("dated")).isEqualTo(datedHistory)
        assertThat(brain.trackMeta.getValue("dated").title).isEqualTo("Dated")
        assertDiagnosticInvariant(brain)
        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10).map { it.trackId }).containsExactly("dated")
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(1))).isEqualTo("dated")
    }

    @Test
    fun `mergeInto never imports metadata without a live ring`() {
        val live = MusicBrain()
        live.trackPlays["kept"] = mutableListOf(now - day)
        live.trackMeta["kept"] = meta("Kept")
        val imported = MusicBrain()
        imported.trackMeta["orphan"] = meta("Orphan")
        imported.trackHistory["orphan"] = history(plays = 9, lastPlayedMs = now - 90 * day)
        imported.trackPlays["orphan"] = mutableListOf()
        imported.trackPlays["merged"] = mutableListOf(now - 2 * day)
        imported.trackMeta["merged"] = meta("Merged")
        imported.trackHistory["merged"] = history(plays = 3, lastPlayedMs = now - 2 * day)

        MusicBrainImport.mergeInto(live, imported, now)

        assertThat(live.trackPlays.keys).containsExactly("kept", "merged")
        assertThat(live.trackMeta.keys).containsExactly("kept", "merged")
        assertThat(live.trackHistory.getValue("orphan").plays).isEqualTo(9)
        assertThat(live.trackHistory.getValue("orphan").lastPlayedMs).isEqualTo(now - 90 * day)
        assertThat(live.trackPlays.getValue("merged")).containsExactly(now - 2 * day)
        assertDiagnosticInvariant(live)
    }

    @Test
    fun `ledger replay with missing timestamps keeps the invariant and truthful history`() {
        val payload =
            ImportOperationPayload(
                replayNowMs = now,
                mergeNowMs = now,
                listens = emptyList(),
                steps =
                    listOf(
                        ImportStepPayload(
                            kind = ImportStepPayload.KIND_TRACKS,
                            tracks =
                                listOf(
                                    ImportTrackPayload(
                                        trackId = "undated",
                                        title = "Undated",
                                        artistKey = "UCfav",
                                        artistDisplay = "Artist",
                                        thumbnail = "thumb",
                                        stamps = emptyList(),
                                        historyPlays = 7,
                                        historyFirstPlayedMs = 0L,
                                        historyLastPlayedMs = 0L,
                                        historyBurstPlays = 0,
                                        historyBurstStartMs = 0L,
                                    ),
                                    ImportTrackPayload(
                                        trackId = "dated",
                                        title = "Dated",
                                        artistKey = "UCfav",
                                        artistDisplay = "Artist",
                                        thumbnail = "thumb",
                                        stamps = listOf(now - 100 * day),
                                        historyPlays = 4,
                                        historyFirstPlayedMs = now - 130 * day,
                                        historyLastPlayedMs = now - 100 * day,
                                        historyBurstPlays = 2,
                                        historyBurstStartMs = now - 101 * day,
                                    ),
                                ),
                        ),
                    ),
            )

        val detached = LedgerReplay.detachedImportBrain(payload)
        assertThat(detached.trackPlays).doesNotContainKey("undated")
        assertThat(detached.trackMeta).doesNotContainKey("undated")
        assertThat(detached.trackHistory.getValue("undated").plays).isEqualTo(7)
        assertThat(detached.trackPlays.getValue("dated")).containsExactly(now - 100 * day)
        assertThat(detached.trackHistory.getValue("dated").plays).isEqualTo(4)
        assertDiagnosticInvariant(detached)

        val merged = LedgerReplay.replayImports(MusicBrain(), listOf(payload))
        assertThat(merged.trackPlays).doesNotContainKey("undated")
        assertThat(merged.trackMeta).doesNotContainKey("undated")
        assertThat(merged.trackHistory.getValue("undated").plays).isEqualTo(7)
        assertDiagnosticInvariant(merged)
    }

    @Test
    fun `prune drops metadata for history-only tracks and empty rings`() {
        val brain = MusicBrain()
        brain.trackPlays["kept"] = mutableListOf(now - day)
        brain.trackMeta["kept"] = meta("Kept")
        brain.trackHistory["kept"] = history(plays = 10, lastPlayedMs = now - day)
        brain.trackMeta["historyOnly"] = meta("History only")
        brain.trackHistory["historyOnly"] = history(plays = 12, lastPlayedMs = now - 90 * day)
        brain.trackPlays["empty"] = mutableListOf()
        brain.trackMeta["empty"] = meta("Empty")

        MusicBrainLearn.prune(brain)

        assertThat(brain.trackPlays.keys).containsExactly("kept")
        assertThat(brain.trackMeta.keys).containsExactly("kept")
        assertThat(brain.trackHistory.getValue("historyOnly").plays).isEqualTo(12)
        assertThat(brain.trackPlays.getValue("kept")).containsExactly(now - day)
        assertDiagnosticInvariant(brain)
    }

    @Test
    fun `pruning at caps keeps metadata tied to surviving non-empty rings`() {
        val brain = MusicBrain()
        repeat(MusicBrainParams.TRACK_PLAYS_MAX + 5) { i ->
            val id = "t$i"
            brain.trackPlays[id] = mutableListOf(now - i * day)
            brain.trackMeta[id] = meta("Track $i")
            brain.trackHistory[id] = history(plays = i + 10, lastPlayedMs = now - i * day)
        }
        brain.trackMeta["historyOnly"] = meta("History only")
        brain.trackHistory["historyOnly"] = history(plays = 10_000, lastPlayedMs = now - 500 * day)

        MusicBrainLearn.prune(brain)

        assertThat(brain.trackPlays).hasSize(MusicBrainParams.TRACK_PLAYS_KEEP)
        assertThat(brain.trackMeta).hasSize(MusicBrainParams.TRACK_PLAYS_KEEP)
        assertThat(brain.trackMeta.keys).containsExactlyElementsIn(brain.trackPlays.keys)
        assertThat(brain.trackMeta).doesNotContainKey("historyOnly")
        assertThat(brain.trackHistory).containsKey("historyOnly")
        assertThat(brain.trackPlays.getValue("t0")).containsExactly(now)
        assertDiagnosticInvariant(brain)
    }

    @Test
    fun `loading a serialized brain drops empty rings and orphan metadata`() {
        val serialized =
            MusicBrainStorage.SerializableMusicBrain(
                schemaVersion = MusicBrainParams.SCHEMA_VERSION,
                trackPlays =
                    mapOf(
                        "valid" to listOf(now - day),
                        "empty" to emptyList(),
                    ),
                trackMeta =
                    mapOf(
                        "valid" to MusicBrainStorage.SerializableTrackMeta("Valid", "Artist", "UCfav", "thumb"),
                        "empty" to MusicBrainStorage.SerializableTrackMeta("Empty", "Artist", "UCfav", "thumb"),
                        "orphan" to MusicBrainStorage.SerializableTrackMeta("Orphan", "Artist", "UCfav", "thumb"),
                    ),
                trackHistory =
                    mapOf(
                        "orphan" to
                            MusicBrainStorage.SerializableTrackHistory(
                                plays = 4,
                                firstPlayedMs = 0L,
                                lastPlayedMs = now - 80 * day,
                                burstPlays = 0,
                                burstStartMs = 0L,
                            ),
                    ),
                totalPlays = 4,
            )

        val brain = serialized.toMusicBrain()

        assertThat(brain.trackPlays.keys).containsExactly("valid")
        assertThat(brain.trackMeta.keys).containsExactly("valid")
        assertThat(brain.trackHistory.getValue("orphan").plays).isEqualTo(4)
        assertThat(brain.trackHistory.getValue("orphan").lastPlayedMs).isEqualTo(now - 80 * day)
        assertDiagnosticInvariant(brain)
    }

    @Test
    fun `serializing a brain omits empty rings and orphan metadata`() {
        val brain = MusicBrain()
        brain.trackPlays["valid"] = mutableListOf(now - day)
        brain.trackMeta["valid"] = meta("Valid")
        brain.trackPlays["empty"] = mutableListOf()
        brain.trackMeta["empty"] = meta("Empty")
        brain.trackMeta["orphan"] = meta("Orphan")
        brain.trackHistory["orphan"] = history(plays = 4, lastPlayedMs = now - 80 * day)

        val serialized = brain.toSerializable()

        assertThat(serialized.trackPlays.keys).containsExactly("valid")
        assertThat(serialized.trackMeta.keys).containsExactly("valid")
        assertThat(serialized.trackHistory).containsKey("orphan")
        assertDiagnosticInvariant(serialized.toMusicBrain())
    }
}
