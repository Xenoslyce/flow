/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.musictitles

import io.github.aedev.flow.data.recommendation.NeuroTokenizer

/**
 * Pure, Android-free view of song titles as topic keys. The keys come from the app's [NeuroTokenizer], so a
 * title topic is directly comparable with the keys the rest of the recommendation engine learns and syncs.
 * No state, no I/O: the caller decides whether the fork toggle is on.
 */
internal class MusicTitleTopicOverlay(
    private val tokenizer: NeuroTokenizer = NeuroTokenizer(),
) {
    companion object {
        /** A single candidate title cannot contribute an unbounded number of topics. */
        const val MAX_TOKENS = 8

        /** Mirrors the passive upload-title ceiling, so title topics never outrank learned taste. */
        const val PASSIVE_MAX_WEIGHT = 0.25

        /** Below three titles a word may be a topic on its own; at three or more it must repeat. */
        const val REPEAT_MIN_TITLES = 3
        const val MAX_TITLES = 24
        const val MAX_TITLE_CHARS = 200
        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    /** Stable, case-folded store key for a title; null when it has no usable text. */
    fun titleKey(title: String): String? =
        tokenizer
            .fold(title.trim())
            .replace(WHITESPACE_REGEX, " ")
            .take(MAX_TITLE_CHARS)
            .trim()
            .takeIf { it.isNotBlank() }

    /** The topic keys a single title stands for, with no repetition requirement. */
    fun keysForTitle(title: String): Set<String> {
        val key = titleKey(title) ?: return emptySet()
        return tokenizer
            .tokenize(key)
            .asSequence()
            .distinct()
            .filterNot(tokenizer::isNoiseTopic)
            .take(MAX_TOKENS)
            .toSet()
    }

    /**
     * Topics a set of listened titles agrees on. Tokens that occur once are dropped once there are enough
     * titles to distinguish a theme from a one-off song, the same gate the channel-title profile uses.
     */
    fun topicsFromTitles(titles: Collection<String>): Map<String, Double> {
        if (titles.isEmpty()) return emptyMap()
        val keys =
            titles
                .asSequence()
                .mapNotNull(::titleKey)
                .distinct()
                .take(MAX_TITLES)
                .toList()
        if (keys.isEmpty()) return emptyMap()
        val counts =
            keys
                .flatMap { key -> tokenizer.tokenize(key).distinct() }
                .filterNot(tokenizer::isNoiseTopic)
                .groupingBy { it }
                .eachCount()
        if (counts.isEmpty()) return emptyMap()
        val minCount = if (keys.size >= REPEAT_MIN_TITLES) 2 else 1
        val repeated = counts.filterValues { it >= minCount }
        if (repeated.isEmpty()) return emptyMap()
        val max = repeated.values.max().toDouble()
        return repeated.entries
            .sortedByDescending { it.value }
            .take(MAX_TOKENS)
            .associate { (topic, count) -> topic to PASSIVE_MAX_WEIGHT * count / max }
    }

    /** How much [title] shares the words of [profile], from 0 (nothing) to 1 (a full topic or more). */
    fun affinity(
        title: String,
        profile: Map<String, Double>,
    ): Double {
        if (profile.isEmpty()) return 0.0
        val hit = keysForTitle(title).sumOf { profile[it] ?: 0.0 }
        return (hit / PASSIVE_MAX_WEIGHT).coerceIn(0.0, 1.0)
    }

    /**
     * Positions of [rankedTitles] after a light nudge toward [profile]. The learned rank still leads: a
     * title can only climb past neighbours within [RANK_NUDGE] of a list's length, and ties keep their order.
     */
    fun reorder(
        rankedTitles: List<String>,
        profile: Map<String, Double>,
    ): List<Int> {
        val n = rankedTitles.size
        if (n <= 1 || profile.isEmpty()) return rankedTitles.indices.toList()
        return rankedTitles.indices.sortedByDescending { position ->
            (1.0 - position.toDouble() / n) + RANK_NUDGE * affinity(rankedTitles[position], profile)
        }
    }
}

/** At most this share of a list's length that a title match can move a song up. */
internal const val RANK_NUDGE = 0.15
