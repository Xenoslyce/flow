/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music.eval

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * In-repo floors for the ULTRA-045 replay harness on synthetic users with planted structure:
 * per-user favorite-next transitions, in-session repeats, and a popularity-skewed catalog.
 * The ordering must match the desktop MLHD+ run (transitions/co-occurrence far above
 * popularity, ACT-R weak alone at next-track, hybrid at least keeping pace with transitions).
 */
class ReplayHarnessTest {
    @Test
    fun `replay harness - report and regression floors`() {
        val users = syntheticUsers(count = 60, listensPerUser = 400, seed = 45)
        val result = ReplayHarness.evaluate(users)
        val report = ReplayHarness.renderReport(result)

        println(report)
        val out = File("build/reports/replay-harness").apply { mkdirs() }
        File(out, "report.txt").writeText(report)

        val popularity = result.arms.getValue(ReplayArm.POPULARITY)
        val transition = result.arms.getValue(ReplayArm.TRANSITION)
        val cooccurrence = result.arms.getValue(ReplayArm.COOC_LAST)
        val actr = result.arms.getValue(ReplayArm.ACT_R)
        val hybrid = result.arms.getValue(ReplayArm.HYBRID)

        assertThat(result.predictions).isGreaterThan(0)
        assertThat(result.actualRepeatShare).isGreaterThan(0.05)
        assertThat(transition.recallAt10).isGreaterThan(popularity.recallAt10 + 0.05)
        assertThat(cooccurrence.recallAt10).isGreaterThan(popularity.recallAt10)
        assertThat(actr.recallAt10).isLessThan(transition.recallAt10)
        assertThat(hybrid.recallAt10).isAtLeast(transition.recallAt10 - 0.02)
        assertThat(hybrid.recallAt30).isAtLeast(transition.recallAt30 - 0.02)
        assertThat(transition.recallAt30).isAtLeast(transition.recallAt10)
        assertThat(hybrid.recallAt30).isAtLeast(hybrid.recallAt10)
    }

    @Test
    fun `replay harness is deterministic`() {
        val users = syntheticUsers(count = 12, listensPerUser = 200, seed = 7)

        assertThat(ReplayHarness.evaluate(users)).isEqualTo(ReplayHarness.evaluate(users))
    }

    @Test
    fun `a user with too little history evaluates to no predictions`() {
        val report =
            ReplayHarness.evaluate(
                listOf(listOf(ReplayListen(atSec = 1_700_000_000L, recordingId = "only"))),
            )

        assertThat(report.predictions).isEqualTo(0)
        assertThat(report.actualRepeatShare).isEqualTo(0.0)
    }

    private fun syntheticUsers(
        count: Int,
        listensPerUser: Int,
        seed: Int,
    ): List<List<ReplayListen>> {
        val rnd = Random(seed)
        return (0 until count).map { user ->
            val catalog = (0 until 120).map { "u$user-t$it" }
            val favorites = catalog.associateWith { catalog.random(rnd) }

            fun skewedPick(): String {
                val index = minOf(rnd.nextInt(catalog.size), rnd.nextInt(catalog.size))
                return catalog[index]
            }
            val rows = ArrayList<ReplayListen>(listensPerUser)
            var at = 1_700_000_000L + user * 1_000_000L
            while (rows.size < listensPerUser) {
                val session = ArrayList<String>()
                session += skewedPick()
                val length = 8 + rnd.nextInt(8)
                while (session.size < length && rows.size + session.size < listensPerUser) {
                    val roll = rnd.nextDouble()
                    val next =
                        when {
                            roll < 0.55 -> favorites.getValue(session.last())
                            roll < 0.75 -> session.random(rnd)
                            else -> skewedPick()
                        }
                    session += next
                }
                for (track in session) {
                    rows += ReplayListen(atSec = at, recordingId = track)
                    at += 180L + rnd.nextLong(120)
                }
                at += 31 * 60L + rnd.nextLong(30 * 60L)
            }
            rows
        }
    }
}
