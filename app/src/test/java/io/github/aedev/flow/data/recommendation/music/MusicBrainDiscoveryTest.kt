/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

class MusicBrainDiscoveryTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun brainWith(vararg tracks: Triple<String, MusicTrackMeta, MusicTrackHistory>): MusicBrain {
        val brain = MusicBrain()
        brain.artistAffinity["UCfav"] = MusicAffinity(plays = 30, score = 0.95, lastPlayed = now - 30 * day, display = "Favourite")
        brain.seenArtists.add("UCfav")
        tracks.forEach { (id, meta, history) ->
            brain.trackMeta[id] = meta
            brain.trackHistory[id] = history
            brain.trackPlays[id] = (0 until musicRingCount(history)).map { history.lastPlayedMs - it * day }.sorted().toMutableList()
        }
        return brain
    }

    private fun musicRingCount(history: MusicTrackHistory): Int = minOf(history.plays, MusicBrainParams.TRACK_RING)

    private fun meta(
        title: String,
        artist: String,
        artistKey: String = "UCfav",
    ) = MusicTrackMeta(title, artist, artistKey, "thumb")

    private fun history(
        plays: Int,
        lastPlayedMs: Long,
        burstPlays: Int = 1,
        burstStartMs: Long = lastPlayedMs - 6 * day,
    ) = MusicTrackHistory(
        plays = plays,
        firstPlayedMs = lastPlayedMs - 300 * day,
        lastPlayedMs = lastPlayedMs,
        burstPlays = burstPlays,
        burstStartMs = if (burstStartMs > 0) burstStartMs else 0L,
    )

    @Test
    fun `forgotten obsessions need imported history beyond the same top artists`() {
        val withoutHistory =
            brainWith(
                Triple("old", meta("Old favourite", "Favourite"), history(plays = 0, lastPlayedMs = 0, burstPlays = 0, burstStartMs = 0)),
            )
        withoutHistory.trackHistory.clear()
        val withHistory =
            brainWith(
                Triple("old", meta("Old favourite", "Favourite"), history(plays = 12, lastPlayedMs = now - 90 * day, burstPlays = 7)),
            )

        assertThat(MusicBrainDiscovery.forgottenObsessions(withoutHistory, now, 10)).isEmpty()
        val picks = MusicBrainDiscovery.forgottenObsessions(withHistory, now, 10)
        assertThat(picks.map { it.trackId }).containsExactly("old")
        assertThat(picks.single().history.plays).isEqualTo(12)
        assertThat(picks.single().history.burstPlays).isEqualTo(7)
        assertThat(picks.single().history.lastPlayedMs).isEqualTo(now - 90 * day)
    }

    @Test
    fun `recent plays and feedback suppress a once loved track`() {
        val dormant = history(plays = 10, lastPlayedMs = now - 80 * day, burstPlays = 5)
        val brain =
            brainWith(
                Triple("flowRecent", meta("Recent Flow", "Favourite"), dormant),
                Triple("importRecent", meta("Recent import", "Favourite"), history(plays = 10, lastPlayedMs = now - 5 * day)),
                Triple("blocked", meta("Blocked artist", "Blocked", "UCblocked"), dormant),
                Triple("disliked", meta("Disliked artist", "Disliked", "UCdisliked"), dormant),
                Triple("kept", meta("Kept", "Favourite"), dormant),
            )
        brain.trackPlays["flowRecent"] = mutableListOf(now - day)
        brain.blockedArtists.add("UCblocked")
        brain.dislikedArtists["UCdisliked"] = now - day

        val picks = MusicBrainDiscovery.forgottenObsessions(brain, now, 10)
        assertThat(picks.map { it.trackId }).containsExactly("kept")
        assertThat(picks.single().history.lastPlayedMs).isEqualTo(now - 80 * day)
    }

    @Test
    fun `a stale live play after the import widens the last played date`() {
        val brain =
            brainWith(
                Triple("old", meta("Old", "Favourite"), history(plays = 10, lastPlayedMs = now - 90 * day, burstPlays = 5)),
            )
        brain.trackPlays["old"] = mutableListOf(now - 30 * day)

        val pick = MusicBrainDiscovery.forgottenObsessions(brain, now, 10).single()

        assertThat(pick.history.plays).isEqualTo(10)
        assertThat(pick.history.lastPlayedMs).isEqualTo(now - 30 * day)
    }

    @Test
    fun `historical bursts beat flat replay counts and clear remasters collapse`() {
        val brain =
            brainWith(
                Triple("flat", meta("Flat", "Favourite"), history(plays = 6, lastPlayedMs = now - 70 * day, burstPlays = 1)),
                Triple(
                    "burst",
                    meta("Burst", "Favourite"),
                    history(plays = 4, lastPlayedMs = now - 80 * day, burstPlays = 4, burstStartMs = now - 84 * day),
                ),
                Triple(
                    "song",
                    meta("Song", "Favourite"),
                    history(plays = 8, lastPlayedMs = now - 60 * day, burstPlays = 3),
                ),
                Triple(
                    "remaster",
                    meta("Song (Remastered 2010)", "Favourite"),
                    history(plays = 9, lastPlayedMs = now - 60 * day, burstPlays = 3),
                ),
                Triple(
                    "live",
                    meta("Song - Live", "Favourite"),
                    history(plays = 8, lastPlayedMs = now - 61 * day, burstPlays = 3),
                ),
            )

        val picks = MusicBrainDiscovery.forgottenObsessions(brain, now, 10).map { it.trackId }

        assertThat(picks).containsExactly("remaster", "live", "burst", "flat")
        assertThat(MusicBrainDiscovery.versionKey(meta("Song", "Favourite")))
            .isEqualTo(MusicBrainDiscovery.versionKey(meta("Song (Remastered 2010)", "Favourite")))
        assertThat(MusicBrainDiscovery.versionKey(meta("Song", "Favourite")))
            .isNotEqualTo(MusicBrainDiscovery.versionKey(meta("Song - Live", "Favourite")))
    }

    @Test
    fun `sparse unmatched or undated history does not invent playable tracks`() {
        val sparse =
            brainWith(
                Triple("few", meta("Few", "Favourite"), history(plays = 3, lastPlayedMs = now - 90 * day, burstPlays = 3)),
                Triple("undated", meta("Undated", "Favourite"), history(plays = 10, lastPlayedMs = 0, burstPlays = 0, burstStartMs = 0)),
            )
        sparse.trackHistory["ghost"] = history(plays = 50, lastPlayedMs = now - 90 * day, burstPlays = 10)

        assertThat(MusicBrainDiscovery.forgottenObsessions(sparse, now, 10)).isEmpty()
        assertThat(MusicBrainDiscovery.surprisePick(sparse, now, emptySet(), Random(1))).isIn(listOf("few", "undated"))
        assertThat(MusicBrainDiscovery.surprisePick(MusicBrain(), now, emptySet(), Random(1))).isNull()
    }

    @Test
    fun `surprise varies where possible and avoids recent and blocked picks`() {
        val brain =
            brainWith(
                Triple("a", meta("A", "Favourite"), history(plays = 10, lastPlayedMs = now - 100 * day, burstPlays = 4)),
                Triple("b", meta("B", "Favourite"), history(plays = 6, lastPlayedMs = now - 50 * day, burstPlays = 2)),
                Triple("c", meta("C", "Favourite"), history(plays = 3, lastPlayedMs = now - 200 * day, burstPlays = 1)),
                Triple("recent", meta("Recent", "Favourite"), history(plays = 20, lastPlayedMs = now - day, burstPlays = 5)),
                Triple(
                    "recentFlow",
                    meta("Recent Flow", "Favourite"),
                    history(plays = 12, lastPlayedMs = now - 120 * day, burstPlays = 4),
                ),
                Triple(
                    "blocked",
                    meta("Blocked", "Blocked", "UCblocked"),
                    history(plays = 20, lastPlayedMs = now - 100 * day, burstPlays = 5),
                ),
            )
        brain.trackPlays["recentFlow"] = mutableListOf(now - day)
        brain.blockedArtists.add("UCblocked")
        brain.dislikedArtists["UCdisliked"] = now - day
        brain.trackMeta["disliked"] = meta("Disliked", "Disliked", "UCdisliked")
        brain.trackHistory["disliked"] = history(plays = 20, lastPlayedMs = now - 100 * day, burstPlays = 5)

        val picks = ArrayList<String>()
        var avoid = emptySet<String>()
        repeat(3) {
            val pick = MusicBrainDiscovery.surprisePick(brain, now, avoid, Random(it + 1))
            assertThat(pick).isNotNull()
            assertThat(avoid).doesNotContain(pick)
            assertThat(pick).isNotEqualTo("recent")
            assertThat(pick).isNotEqualTo("recentFlow")
            assertThat(pick).isNotEqualTo("blocked")
            assertThat(pick).isNotEqualTo("disliked")
            picks += pick!!
            avoid = avoid + pick
        }

        assertThat(picks.toSet()).containsExactly("a", "b", "c")
    }

    @Test
    fun `already imported tracks with only their legacy ring yield both discoveries without reimport`() {
        val old = now - 120 * day
        val stamps = (0 until MusicBrainParams.TRACK_RING).map { old + it * 120_000L }.sorted()
        val legacy =
            MusicBrainStorage
                .SerializableMusicBrain(
                    schemaVersion = MusicBrainParams.SCHEMA_VERSION,
                    artistAffinity =
                        mapOf(
                            "UCfav" to
                                MusicBrainStorage.SerializableAffinity(
                                    plays = 8,
                                    score = 0.9,
                                    lastPlayed = stamps.last(),
                                    display = "Favourite",
                                ),
                        ),
                    trackPlays = mapOf("old" to stamps),
                    trackMeta = mapOf("old" to MusicBrainStorage.SerializableTrackMeta("Old", "Favourite", "UCfav", "thumb")),
                    totalPlays = 8,
                ).toMusicBrain()

        val picks = MusicBrainDiscovery.forgottenObsessions(legacy, now, 10)

        assertThat(picks.map { it.trackId }).containsExactly("old")
        assertThat(picks.single().history.plays).isEqualTo(MusicBrainParams.TRACK_RING)
        assertThat(picks.single().history.burstPlays).isEqualTo(MusicBrainParams.TRACK_RING)
        assertThat(MusicBrainDiscovery.surprisePick(legacy, now, emptySet(), Random(1))).isEqualTo("old")
    }

    @Test
    fun `legacy or replaced brain data drops removed import history`() {
        val removed =
            MusicBrainStorage
                .SerializableMusicBrain(
                    schemaVersion = MusicBrainParams.SCHEMA_VERSION,
                    artistAffinity =
                        mapOf(
                            "UCfav" to
                                MusicBrainStorage.SerializableAffinity(
                                    plays = 30,
                                    score = 0.95,
                                    lastPlayed = now - 30 * day,
                                    display = "Favourite",
                                ),
                        ),
                    trackPlays = mapOf("old" to listOf(now - 90 * day)),
                    trackMeta = mapOf("old" to MusicBrainStorage.SerializableTrackMeta("Old", "Favourite", "UCfav", "thumb")),
                ).toMusicBrain()

        val restored =
            brainWith(
                Triple("old", meta("Old", "Favourite"), history(plays = 12, lastPlayedMs = now - 90 * day, burstPlays = 7)),
            ).toSerializable().toMusicBrain()

        assertThat(MusicBrainDiscovery.forgottenObsessions(removed, now, 10)).isEmpty()
        assertThat(restored.trackHistory.getValue("old"))
            .isEqualTo(MusicTrackHistory(12, now - 390 * day, now - 90 * day, 7, now - 96 * day))
        assertThat(MusicBrainDiscovery.forgottenObsessions(restored, now, 10).map { it.trackId })
            .containsExactly("old")
    }
}
