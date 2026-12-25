/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OfficialEpisodeMarkersTest {
    @Test
    fun `parses search durations in both clock shapes`() {
        assertThat(OfficialEpisodeMarkers.parseDurationSeconds("7:28")).isEqualTo(448)
        assertThat(OfficialEpisodeMarkers.parseDurationSeconds("1:49:20")).isEqualTo(6560)
        assertThat(OfficialEpisodeMarkers.parseDurationSeconds("0:47")).isEqualTo(47)
        assertThat(OfficialEpisodeMarkers.parseDurationSeconds("LIVE")).isNull()
        assertThat(OfficialEpisodeMarkers.parseDurationSeconds(null)).isNull()
        assertThat(OfficialEpisodeMarkers.parseDurationSeconds("bad")).isNull()
    }

    @Test
    fun `matches the observed marker phrasings and rejects near misses`() {
        assertThat(OfficialEpisodeMarkers.markerMatches("Magic Xylophone | S1 E1 | Full Episode | Bluey", 1, 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.markerMatches("Pilot | ALF | Original Broadcast FULL Episode: S1 Ep1", 1, 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.markerMatches("ALF: Season 1 Episode 1 - A.L.F.", 1, 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.markerMatches("Bluey S01E01 Full Episode", 1, 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.markerMatches("The Power 1x01 Full Episode", 1, 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.markerMatches("S1 E10 Full Episode", 1, 10)).isTrue()
        assertThat(OfficialEpisodeMarkers.markerMatches("S1 E10 Full Episode", 1, 1)).isFalse()
        assertThat(OfficialEpisodeMarkers.markerMatches("Season 1 Full Episodes", 1, 1)).isFalse()
    }

    @Test
    fun `a different episode marker is a conflict, an exact marker is not`() {
        assertThat(OfficialEpisodeMarkers.conflictingMarkerPresent("FULL Episode: S2 Ep2", 1, 2)).isTrue()
        assertThat(OfficialEpisodeMarkers.conflictingMarkerPresent("Season 1 Episode 2 Episode Clip", 1, 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.conflictingMarkerPresent("FULL Episode: S1 Ep2", 1, 2)).isFalse()
        assertThat(OfficialEpisodeMarkers.conflictingMarkerPresent("Our Stuff - We Bare Bears", 1, 1)).isFalse()
    }

    @Test
    fun `numbered short-form series match only their own ordinal`() {
        assertThat(OfficialEpisodeMarkers.seriesOrdinalMatches("Haha You Clowns", "HAHA YOU CLOWNS 01: Movie Night", 1)).isTrue()
        assertThat(OfficialEpisodeMarkers.seriesOrdinalMatches("Haha You Clowns", "HAHA YOU CLOWNS 02: Pool Party", 1)).isFalse()
        assertThat(OfficialEpisodeMarkers.seriesOrdinalMatches("Haha You Clowns", "HAHA YOU CLOWNS 02: Pool Party", 2)).isTrue()
        assertThat(OfficialEpisodeMarkers.seriesOrdinalMatches("Regular Show", "Regular Show 2024 Highlights", 2)).isFalse()
        assertThat(OfficialEpisodeMarkers.seriesOrdinalMatches("Bluey", "Season 1 Full Episodes | Bluey", 1)).isFalse()
    }

    @Test
    fun `episode names match as full word sequences across punctuation`() {
        assertThat(
            OfficialEpisodeMarkers.episodeTitleWordsPresent(
                "Desmond's Big Day Out",
                "SMILING FRIENDS | Desmond's Big Day Out | adult swim",
            ),
        ).isTrue()
        assertThat(OfficialEpisodeMarkers.episodeTitleWordsPresent("A.L.F.", "\u201cA.L.F.\u201d | ALF | FULL Episode: S1 Ep1")).isTrue()
        assertThat(OfficialEpisodeMarkers.episodeTitleWordsPresent("Keepy Uppy", "Keepy Uppy / Magic Xylophone / Shadowlands")).isTrue()
        assertThat(
            OfficialEpisodeMarkers.episodeTitleWordsPresent("Strangers in the Night", "Pilot | ALF | FULL Episode: S1 Ep1"),
        ).isFalse()
        assertThat(OfficialEpisodeMarkers.episodeTitleWordsPresent("Hospital", "Doctor Bluey and Nurse Bingo | Hospital | Bluey")).isTrue()
    }

    @Test
    fun `full episode signal is the singular phrase only`() {
        assertThat(OfficialEpisodeMarkers.fullEpisodeSignal("Magic Xylophone | S1 E1 | Full Episode | Bluey")).isTrue()
        assertThat(OfficialEpisodeMarkers.fullEpisodeSignal("Original Broadcast FULL Episode: S1 Ep2")).isTrue()
        assertThat(OfficialEpisodeMarkers.fullEpisodeSignal("Full Episodes from @ALFtvOfficial")).isFalse()
        assertThat(OfficialEpisodeMarkers.fullEpisodeSignal("Season 1 Full Episodes | Bluey")).isFalse()
        assertThat(OfficialEpisodeMarkers.fullEpisodeSignal("FULL EPISODES: Terror Tales of the Park I & II")).isFalse()
    }

    @Test
    fun `preview signals catch clips and trailers but never a pilot`() {
        assertThat(OfficialEpisodeMarkers.previewOrClipSignal("Bluey Season 1 Episode 2 Hospital Episode Clip")).isTrue()
        assertThat(OfficialEpisodeMarkers.previewOrClipSignal("Haha, You Clowns | EARLY PREVIEW: Viral")).isTrue()
        assertThat(OfficialEpisodeMarkers.previewOrClipSignal("HAHA, YOU CLOWNS - OFFICIAL TRAILER")).isTrue()
        assertThat(OfficialEpisodeMarkers.previewOrClipSignal("Pilot | ALF | Original Broadcast FULL Episode: S1 Ep1")).isFalse()
        assertThat(OfficialEpisodeMarkers.previewOrClipSignal("FULL EPISODE: Burrito | We Bare Bears")).isFalse()
    }

    @Test
    fun `compilations are detected from multiple catalog names or collection phrasing`() {
        val blueyNames = listOf("Magic Xylophone", "Hospital", "Keepy Uppy", "Daddy Robot", "Shadowlands")
        assertThat(
            OfficialEpisodeMarkers.compilationSignal("Keepy Uppy / Magic Xylophone / Shadowlands | S1 E1 | Full Episode", blueyNames),
        ).isTrue()
        assertThat(OfficialEpisodeMarkers.compilationSignal("We Bare Bears EVERY Episode of Season One", listOf("Our Stuff"))).isTrue()
        assertThat(OfficialEpisodeMarkers.compilationSignal("Regular Show: Full Season 6 Marathon", emptyList())).isTrue()
        assertThat(OfficialEpisodeMarkers.compilationSignal("Full Episodes from @ALFtvOfficial", listOf("A.L.F."))).isFalse()
        assertThat(OfficialEpisodeMarkers.compilationSignal("Magic Xylophone | S1 E1 | Full Episode", blueyNames)).isFalse()
    }

    @Test
    fun `single episodes fall inside the generic duration band`() {
        assertThat(OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(137)).isTrue()
        assertThat(OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(448)).isTrue()
        assertThat(OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(1459)).isTrue()
        assertThat(OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(47)).isFalse()
        assertThat(OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(59)).isFalse()
        assertThat(OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(3600)).isFalse()
    }

    @Test
    fun `sums media playlist durations for the anti-template check`() {
        val playlist =
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.013968,
            seg1.jpg
            #EXTINF:5.990748,
            seg2.jpg
            #EXT-X-ENDLIST
            """.trimIndent()
        assertThat(OfficialEpisodeMarkers.sumExtinfSeconds(playlist)).isWithin(0.001).of(12.004716)
        assertThat(OfficialEpisodeMarkers.sumExtinfSeconds("#EXTM3U")).isEqualTo(0.0)
    }
}
