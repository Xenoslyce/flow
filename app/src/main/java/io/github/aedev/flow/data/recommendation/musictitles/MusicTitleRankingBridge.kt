/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.musictitles

/**
 * Pure bridge between the fork's title overlay and the recommendation ranking: the caller owns the
 * opt-in state, so when it is off the learned ranking scores are returned untouched.
 */
internal object MusicTitleRankingBridge {
    private val overlay = MusicTitleTopicOverlay()

    fun merge(
        rankingScores: Map<String, Double>,
        titleTopics: Map<String, Double>,
        enabled: Boolean,
    ): Map<String, Double> = if (enabled) overlay.maxMerge(rankingScores, titleTopics) else rankingScores
}
