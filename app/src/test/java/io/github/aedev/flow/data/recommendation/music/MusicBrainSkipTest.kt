/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The asymmetry the skip verdict exists for: an unheard song must not teach the
 * engine anything about the artist, a tired song must rest without hurting the
 * artist, and only repeated deliberate skips reach the reversible dislike.
 */
class MusicBrainSkipTest {
    private val now = 1_700_000_000_000L
    private val day = 86_400_000L

    private fun signal(
        trackId: String,
        artistKey: String,
    ) = MusicSignal(
        trackId = trackId,
        artistKey = artistKey,
        artistDisplay = artistKey,
        percentPlayed = 1.0,
        title = "Track $trackId",
    )

    private fun play(
        brain: MusicBrain,
        trackId: String,
        artistKey: String,
        times: Int,
    ) {
        repeat(times) { i ->
            MusicBrainLearn.applyMusicSignal(
                brain,
                signal(trackId, artistKey),
                MusicBrainParams.milestones.toList(),
                now + i * 1_000L,
                coArtist = null,
            )
        }
    }

    @Test
    fun `skip of an unheard artist leaves taste alone and blames the lane`() {
        val brain = MusicBrain()

        val outcome =
            MusicBrainSkips.apply(
                brain,
                trackId = "newSong",
                artistKey = "UCnew",
                percentPlayed = 0.08,
                lane = MusicBrainRanker.SURFACE_RADIO,
                nowMs = now,
            )

        assertThat(outcome.verdict).isEqualTo(MusicSkipVerdict.COLD_SKIP)
        assertThat(brain.artistAffinity).isEmpty()
        assertThat(brain.restedTracks).isEmpty()
        assertThat(brain.artistSkipEvents).isEmpty()
        assertThat(brain.laneMiss[MusicBrainRanker.SURFACE_RADIO] ?: 0.0).isGreaterThan(0.0)
    }

    @Test
    fun `a listen past the first milestone is not a skip`() {
        val brain = MusicBrain()
        play(brain, "t1", "UCa", times = 1)

        val outcome = MusicBrainSkips.classify(brain, "t2", "UCa", percentPlayed = 0.20, nowMs = now)

        assertThat(outcome.verdict).isEqualTo(MusicSkipVerdict.NONE)
    }

    @Test
    fun `warm skip rests the song and keeps the artist untouched`() {
        val brain = MusicBrain()
        play(brain, "t1", "UCa", times = 2)
        val score = brain.artistAffinity["UCa"]?.score

        val outcome = MusicBrainSkips.apply(brain, "t2", "UCa", percentPlayed = 0.09, lane = null, nowMs = now)

        assertThat(outcome.verdict).isEqualTo(MusicSkipVerdict.WARM_SKIP)
        assertThat(MusicBrainSkips.isRested(brain, "t2", now)).isTrue()
        assertThat(MusicBrainSkips.isRested(brain, "t1", now)).isFalse()
        assertThat(brain.artistAffinity["UCa"]?.score).isEqualTo(score)
    }

    @Test
    fun `a played song rests as fatigue without touching the artist`() {
        val brain = MusicBrain()
        play(brain, "t1", "UCa", times = 4)
        val score = brain.artistAffinity["UCa"]?.score
        val plays = brain.artistAffinity["UCa"]?.plays

        val outcome = MusicBrainSkips.apply(brain, "t1", "UCa", percentPlayed = 0.05, lane = null, nowMs = now)

        assertThat(outcome.verdict).isEqualTo(MusicSkipVerdict.FATIGUE)
        assertThat(brain.artistAffinity["UCa"]?.score).isEqualTo(score)
        assertThat(brain.artistAffinity["UCa"]?.plays).isEqualTo(plays)
        assertThat(MusicBrainSkips.isRested(brain, "t1", now)).isTrue()
    }

    @Test
    fun `radio skips build a streak and a real listen clears it`() {
        val brain = MusicBrain()
        repeat(3) { i ->
            MusicBrainSkips.apply(brain, "s$i", "UCnew", 0.08, MusicBrainRanker.SURFACE_RADIO, now)
        }

        assertThat(brain.radioSkipStreak).isEqualTo(MusicBrainParams.RADIO_SKIP_STREAK_CAP)
        assertThat(brain.lastSkippedArtistKey).isEqualTo("UCnew")

        play(brain, "landed", "UCother", times = 1)

        assertThat(brain.radioSkipStreak).isEqualTo(0)
        assertThat(brain.lastSkippedArtistKey).isEmpty()
    }

    @Test
    fun `an explicit not interested retires the exact song for a month`() {
        val brain = MusicBrain()

        MusicBrainSkips.restOnNotInterested(brain, "banned", now)

        assertThat(MusicBrainSkips.isRested(brain, "banned", now + 29 * day)).isTrue()
        assertThat(MusicBrainSkips.isRested(brain, "banned", now + 31 * day)).isFalse()
        assertThat(brain.artistAffinity).isEmpty()
    }

    @Test
    fun `rest expires on its own`() {
        val brain = MusicBrain()
        play(brain, "t1", "UCa", times = 1)
        MusicBrainSkips.apply(brain, "t2", "UCa", percentPlayed = 0.09, lane = null, nowMs = now)

        assertThat(MusicBrainSkips.isRested(brain, "t2", now + 8 * day)).isFalse()
    }

    @Test
    fun `three deliberate skips of a well-played artist start a reversible cooldown`() {
        val brain = MusicBrain()
        play(brain, "t0", "UCa", times = 3)
        play(brain, "t1", "UCa", times = 3)

        val first = MusicBrainSkips.apply(brain, "s1", "UCa", 0.10, lane = null, nowMs = now)
        val second = MusicBrainSkips.apply(brain, "s2", "UCa", 0.10, lane = null, nowMs = now)
        val third = MusicBrainSkips.apply(brain, "s3", "UCa", 0.10, lane = null, nowMs = now)

        assertThat(first.verdict).isEqualTo(MusicSkipVerdict.WARM_SKIP)
        assertThat(second.verdict).isEqualTo(MusicSkipVerdict.WARM_SKIP)
        assertThat(third.verdict).isEqualTo(MusicSkipVerdict.AVERSION)
        assertThat(brain.dislikedArtists).containsKey("UCa")
        assertThat(brain.blockedArtists).doesNotContain("UCa")
    }

    @Test
    fun `three skips cannot cool down an artist with almost no play history`() {
        val brain = MusicBrain()
        play(brain, "t0", "UCa", times = 2)

        val verdicts =
            listOf("s1", "s2", "s3").map { trackId ->
                MusicBrainSkips.apply(brain, trackId, "UCa", 0.10, lane = null, nowMs = now).verdict
            }

        assertThat(verdicts).containsExactly(MusicSkipVerdict.WARM_SKIP, MusicSkipVerdict.WARM_SKIP, MusicSkipVerdict.WARM_SKIP)
        assertThat(brain.dislikedArtists).doesNotContainKey("UCa")
        assertThat(brain.artistSkipEvents).isEmpty()
    }

    @Test
    fun `repeated skips never escalate the cooldown into a block`() {
        val brain = MusicBrain()
        play(brain, "t0", "UCa", times = 3)
        play(brain, "t1", "UCa", times = 3)

        repeat(5) { i ->
            MusicBrainSkips.apply(brain, "s$i", "UCa", 0.10, lane = null, nowMs = now)
        }

        assertThat(brain.dislikedArtists).containsKey("UCa")
        assertThat(brain.blockedArtists).doesNotContain("UCa")
    }

    @Test
    fun `fatigue wins over aversion for an artist the user loves`() {
        val brain = MusicBrain()
        play(brain, "t1", "UCa", times = 6)
        MusicBrainSkips.apply(brain, "t2", "UCa", 0.10, lane = null, nowMs = now)
        MusicBrainSkips.apply(brain, "t3", "UCa", 0.10, lane = null, nowMs = now)
        val score = brain.artistAffinity["UCa"]?.score

        val outcome = MusicBrainSkips.apply(brain, "t1", "UCa", 0.05, lane = null, nowMs = now)

        assertThat(outcome.verdict).isEqualTo(MusicSkipVerdict.FATIGUE)
        assertThat(brain.dislikedArtists).doesNotContainKey("UCa")
        assertThat(brain.artistAffinity["UCa"]?.score).isEqualTo(score)
    }

    @Test
    fun `a rested song leaves the ranking until its rest ends`() {
        val brain = MusicBrain()
        play(brain, "t1", "UCa", times = 2)
        play(brain, "t2", "UCb", times = 2)

        MusicBrainSkips.apply(brain, "t1", "UCa", percentPlayed = 0.05, lane = null, nowMs = now)

        val candidates =
            listOf(
                MusicRankInput(trackId = "t1", artistKey = "UCa"),
                MusicRankInput(trackId = "t2", artistKey = "UCb"),
            )
        val order = MusicBrainRanker.rank(brain, candidates, MusicBrainRanker.SURFACE_RADIO, now)

        assertThat(order).containsExactly(1)
    }

    @Test
    fun `album plays are learned for the ranker`() {
        val brain = MusicBrain()
        val withAlbum =
            signal("t1", "UCa").copy(album = "Record", albumId = "MPREalbum")
        MusicBrainLearn.applyMusicSignal(
            brain,
            withAlbum,
            MusicBrainParams.milestones.toList(),
            now,
            coArtist = null,
        )

        assertThat(brain.albumAffinity).containsKey("MPREalbum")
        assertThat(brain.trackMeta["t1"]?.album).isEqualTo("Record")
    }

    @Test
    fun `release year is learned with the track and survives a yearless relisten`() {
        val brain = MusicBrain()
        val dated = signal("t1", "UCa").copy(album = "Record", albumId = "MPREalbum", year = 2019)
        MusicBrainLearn.applyMusicSignal(brain, dated, MusicBrainParams.milestones.toList(), now, coArtist = null)
        MusicBrainLearn.applyMusicSignal(brain, signal("t1", "UCa"), MusicBrainParams.milestones.toList(), now + 1_000, coArtist = null)

        assertThat(brain.trackMeta["t1"]?.year).isEqualTo(2019)
    }
}
