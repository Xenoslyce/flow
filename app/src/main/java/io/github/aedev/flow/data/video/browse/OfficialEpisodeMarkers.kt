/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * Word-aware identity gates for official episode uploads. Every gate runs on normalized text
 * so casing, punctuation and accents never decide an episode match, and every rejection is
 * attributable to one of these rules.
 */
internal object OfficialEpisodeMarkers {
    private const val MIN_FULL_EPISODE_SECONDS = 60
    private const val MAX_FULL_EPISODE_SECONDS = 2_700

    /** "S1 E1", "S1 Ep1", "S01E01" and "1x01" after normalization. */
    private val CompactMarker =
        Regex("""\bs\s*0*(\d{1,2})\s*(?:e|ep)\s*0*(\d{1,3})\b""")
    private val CrossMarker = Regex("""\b0*(\d{1,2})\s*x\s*0*(\d{1,3})\b""")
    private val SpelledMarker =
        Regex("""\bseason\s+0*(\d{1,2})\s+episode\s+0*(\d{1,3})\b""")

    /** Full episodes are named with the singular phrase; the plural form names collections. */
    private val FullEpisodePhrase = Regex("""\bfull\sepisode\b""")

    private val PreviewWords =
        listOf("clip", "preview", "trailer", "teaser", "promo", "sneak peek", "episode clip", "highlight")
    private val CompilationWords =
        listOf("compilation", "marathon", "every episode", "all episodes", "collection", "best of")

    /**
     * Every season/episode marker found in [text]. Markers are read from the publisher's own
     * title because descriptions may reference adjacent episodes.
     */
    fun seasonEpisodeMarkers(text: String): List<Pair<Int, Int>> {
        val normalized = ProviderText.normalized(text)
        if (normalized.isEmpty()) return emptyList()
        val markers = ArrayList<Pair<Int, Int>>(2)
        for (regex in listOf(CompactMarker, CrossMarker, SpelledMarker)) {
            for (match in regex.findAll(normalized)) {
                val season = match.groupValues[1].toIntOrNull() ?: continue
                val episode = match.groupValues[2].toIntOrNull() ?: continue
                markers += season to episode
            }
        }
        return markers.distinct()
    }

    fun markerMatches(
        text: String,
        season: Int,
        episode: Int,
    ): Boolean = seasonEpisodeMarkers(text).any { it.first == season && it.second == episode }

    /**
     * A title carrying any season/episode marker that is not the requested one is a different
     * episode. Such a candidate is rejected instead of silently standing in for the request.
     */
    fun conflictingMarkerPresent(
        text: String,
        season: Int,
        episode: Int,
    ): Boolean = seasonEpisodeMarkers(text).any { it.first != season || it.second != episode }

    /**
     * Some official uploads number episodes directly after the series name, for example a
     * short-form series published as numbered shorts. The ordinal must directly follow the
     * series words so a stray number elsewhere in the title never matches.
     */
    fun seriesOrdinalMatches(
        seriesTitle: String,
        text: String,
        episode: Int,
    ): Boolean {
        val series = ProviderText.normalized(seriesTitle)
        if (series.isEmpty()) return false
        val ordinal = Regex("""\b${Regex.escape(series)}\s*0*$episode\b""")
        return ordinal.containsMatchIn(ProviderText.normalized(text))
    }

    /** The catalog episode name must appear as its full word sequence. */
    fun episodeTitleWordsPresent(
        episodeTitle: String,
        text: String,
    ): Boolean {
        val name = ProviderText.normalized(episodeTitle)
        if (name.isEmpty()) return false
        return ProviderText.wordsContain(text, episodeTitle)
    }

    fun fullEpisodeSignal(text: String): Boolean = FullEpisodePhrase.containsMatchIn(ProviderText.normalized(text))

    fun previewOrClipSignal(text: String): Boolean = ProviderText.containsAnyMarker(text, PreviewWords)

    /**
     * A title naming two or more distinct catalog episodes of the same series is a collection,
     * not the single requested episode. Explicit collection phrases count as well.
     */
    fun compilationSignal(
        text: String,
        seriesEpisodeTitles: List<String>,
    ): Boolean {
        if (ProviderText.containsAnyMarker(text, CompilationWords)) return true
        if (seriesEpisodeTitles.isEmpty()) return false
        val present =
            seriesEpisodeTitles.count { title ->
                title.isNotBlank() && ProviderText.wordsContain(text, title)
            }
        return present >= 2
    }

    /**
     * A single full episode is at least a minute and under 45 minutes. The band is generic on
     * purpose: catalog runtimes are unreliable, and both short-form episodes and half-hour
     * sitcoms must pass while clip compilations and livestreams fail on other gates.
     */
    fun isPlausibleFullEpisodeDuration(seconds: Int): Boolean = seconds in MIN_FULL_EPISODE_SECONDS..MAX_FULL_EPISODE_SECONDS

    /** Summed EXTINF durations of one media playlist, the anti-template duration check. */
    fun sumExtinfSeconds(playlist: String): Double {
        var total = 0.0
        for (line in playlist.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("#EXTINF:")) continue
            val value = trimmed.removePrefix("#EXTINF:").substringBefore(',')
            total += value.toDoubleOrNull() ?: 0.0
        }
        return total
    }

    /** "7:28" and "1:49:20" style search durations in seconds. */
    fun parseDurationSeconds(lengthText: String?): Int? {
        val text = lengthText?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = text.split(":")
        if (parts.size !in 2..3) return null
        var seconds = 0
        for (part in parts) {
            val value = part.toIntOrNull() ?: return null
            if (value < 0) return null
            seconds = seconds * 60 + value
        }
        return seconds
    }
}
