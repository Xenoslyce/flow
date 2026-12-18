/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music.eval

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/** One listen in a per-user chronological replay (ULTRA-045): second stamp + recording id. */
data class ReplayListen(
    val atSec: Long,
    val recordingId: String,
)

enum class ReplayArm {
    POPULARITY,
    TRANSITION,
    COOC_LAST,
    ACT_R,
    HYBRID,
}

data class ReplayArmResult(
    val recallAt10: Double,
    val recallAt30: Double,
    val predictedRepeatShare: Double,
)

data class ReplayReport(
    val predictions: Int,
    val actualRepeatShare: Double,
    val arms: Map<ReplayArm, ReplayArmResult>,
)

/**
 * Offline next-track replay harness (ULTRA-045), ported from the MLHD+ experiment that ran on
 * desktop Python: per user, a chronological 75/25 split, single-user models trained on the
 * first part only, and five scoring arms (popularity, in-session transitions, co-occurrence
 * with the seed, ACT-R base-level activation, and the hybrid) evaluated on every next track of
 * the held-out part. Score formulas and the candidate set match the Python run; the one
 * deliberate deviation is tie-breaking — Python ranked a hash set, this harness breaks ties by
 * recording id so runs are reproducible. Real-data reference numbers are on relay ticket
 * ULTRA-045; this in-repo harness runs on synthetic users only.
 */
object ReplayHarness {
    private const val GAP_SEC = 30 * 60L
    private const val TOP_POPULAR = 50

    fun evaluate(users: List<List<ReplayListen>>): ReplayReport {
        val hits10 = ReplayArm.entries.associateWith { 0 }.toMutableMap()
        val hits30 = ReplayArm.entries.associateWith { 0 }.toMutableMap()
        val predictedRepeat = ReplayArm.entries.associateWith { 0 }.toMutableMap()
        var actualRepeat = 0
        var predictions = 0
        for (user in users) {
            val outcome = evaluateUser(user)
            predictions += outcome.predictions
            actualRepeat += outcome.actualRepeat
            for (arm in ReplayArm.entries) {
                hits10[arm] = hits10.getValue(arm) + outcome.hits10.getValue(arm)
                hits30[arm] = hits30.getValue(arm) + outcome.hits30.getValue(arm)
                predictedRepeat[arm] = predictedRepeat.getValue(arm) + outcome.predictedRepeat.getValue(arm)
            }
        }
        val total = max(predictions, 1).toDouble()
        return ReplayReport(
            predictions = predictions,
            actualRepeatShare = actualRepeat / total,
            arms =
                ReplayArm.entries.associateWith { arm ->
                    ReplayArmResult(
                        recallAt10 = hits10.getValue(arm) / total,
                        recallAt30 = hits30.getValue(arm) / total,
                        predictedRepeatShare = predictedRepeat.getValue(arm) / total,
                    )
                },
        )
    }

    private data class UserOutcome(
        val predictions: Int,
        val actualRepeat: Int,
        val hits10: Map<ReplayArm, Int>,
        val hits30: Map<ReplayArm, Int>,
        val predictedRepeat: Map<ReplayArm, Int>,
    )

    private fun evaluateUser(rows: List<ReplayListen>): UserOutcome {
        val hits10 = ReplayArm.entries.associateWith { 0 }.toMutableMap()
        val hits30 = ReplayArm.entries.associateWith { 0 }.toMutableMap()
        val predictedRepeat = ReplayArm.entries.associateWith { 0 }.toMutableMap()
        val cut = (rows.size * 0.75).toInt()
        val train = rows.subList(0, cut)
        if (train.isEmpty()) return UserOutcome(0, 0, hits10, hits30, predictedRepeat)
        val test = rows.subList(cut, rows.size)

        val popularity = HashMap<String, Int>()
        val firstSeen = HashMap<String, Int>()
        val plays = HashMap<String, MutableList<Long>>()
        train.forEachIndexed { index, listen ->
            popularity[listen.recordingId] = popularity.getOrDefault(listen.recordingId, 0) + 1
            firstSeen.putIfAbsent(listen.recordingId, index)
            plays.getOrPut(listen.recordingId) { ArrayList() } += listen.atSec
        }
        val transitions = HashMap<String, HashMap<String, Int>>()
        val cooccurrence = HashMap<String, HashMap<String, Int>>()
        for (session in sessions(train)) {
            for (i in session.indices) {
                val track = session[i]
                if (i + 1 < session.size) {
                    val next = session[i + 1]
                    transitions.getOrPut(track) { HashMap() }[next] =
                        transitions.getValue(track).getOrDefault(next, 0) + 1
                }
                for (other in session.toSet()) {
                    if (other != track) {
                        cooccurrence.getOrPut(track) { HashMap() }[other] =
                            cooccurrence.getValue(track).getOrDefault(other, 0) + 1
                    }
                }
            }
        }
        val topPopular =
            popularity.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { firstSeen.getValue(it.key) })
                .take(TOP_POPULAR)
                .map { it.key }
        val now = train.last().atSec
        val actrCache = HashMap<String, Double>()

        fun actr(track: String): Double =
            actrCache.getOrPut(track) {
                val stamps = plays[track].orEmpty()
                if (stamps.isEmpty()) {
                    0.0
                } else {
                    val sum = stamps.sumOf { stamp -> max((now - stamp) / 3600.0, 0.05).pow(-0.5) }
                    if (sum > 0) max(ln(sum), 0.0) else 0.0
                }
            }

        var actualRepeat = 0
        var predictions = 0
        for (session in sessions(test)) {
            for (i in 0 until session.size - 1) {
                val seed = session[i]
                val next = session[i + 1]
                val prefix = session.subList(0, i + 1)
                val prefixSet = prefix.toSet()
                predictions++
                if (next in prefixSet) actualRepeat++
                val candidates =
                    (topPopular + transitions[seed].orEmpty().keys + cooccurrence[seed].orEmpty().keys + prefix.takeLast(5)).toSet()
                for (arm in ReplayArm.entries) {
                    fun score(track: String): Double =
                        when (arm) {
                            ReplayArm.POPULARITY -> {
                                popularity.getOrDefault(track, 0).toDouble()
                            }

                            ReplayArm.TRANSITION -> {
                                (transitions[seed]?.getOrDefault(track, 0) ?: 0) * 10.0 +
                                    popularity.getOrDefault(track, 0) * 0.01
                            }

                            ReplayArm.COOC_LAST -> {
                                (cooccurrence[seed]?.getOrDefault(track, 0) ?: 0) * 10.0 +
                                    popularity.getOrDefault(track, 0) * 0.01
                            }

                            ReplayArm.ACT_R -> {
                                actr(track)
                            }

                            ReplayArm.HYBRID -> {
                                (transitions[seed]?.getOrDefault(track, 0) ?: 0) * 3.0 +
                                    actr(track) +
                                    (cooccurrence[seed]?.getOrDefault(track, 0) ?: 0) * 0.1
                            }
                        }
                    val ranked = candidates.sortedWith(compareByDescending<String> { score(it) }.thenBy { it })
                    if (next in ranked.take(10)) hits10[arm] = hits10.getValue(arm) + 1
                    if (next in ranked.take(30)) hits30[arm] = hits30.getValue(arm) + 1
                    if (ranked.isNotEmpty() && ranked.first() in prefixSet) {
                        predictedRepeat[arm] = predictedRepeat.getValue(arm) + 1
                    }
                }
            }
        }
        return UserOutcome(predictions, actualRepeat, hits10, hits30, predictedRepeat)
    }

    private fun sessions(rows: List<ReplayListen>): List<List<String>> {
        val out = ArrayList<List<String>>()
        var current = ArrayList<String>()
        var previous: Long? = null
        for (listen in rows) {
            val prev = previous
            if (prev != null && listen.atSec - prev > GAP_SEC && current.isNotEmpty()) {
                out += current
                current = ArrayList()
            }
            current += listen.recordingId
            previous = listen.atSec
        }
        if (current.isNotEmpty()) out += current
        return out
    }

    fun renderReport(report: ReplayReport): String =
        buildString {
            appendLine("REPLAY HARNESS (ULTRA-045 port, synthetic users)")
            appendLine("predictions=${report.predictions} actual-repeat-share=${"%.3f".format(report.actualRepeatShare)}")
            for (arm in ReplayArm.entries) {
                val result = report.arms.getValue(arm)
                appendLine(
                    "  ${arm.name.lowercase()} R@10=${"%.3f".format(result.recallAt10)} " +
                        "R@30=${"%.3f".format(result.recallAt30)} pred-repeat=${"%.3f".format(result.predictedRepeatShare)}",
                )
            }
        }
}
