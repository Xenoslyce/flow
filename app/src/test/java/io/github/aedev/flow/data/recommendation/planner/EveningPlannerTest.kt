package io.github.aedev.flow.data.recommendation.planner

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * ULTRA-056 planner fixtures (blueprint cases V19-V23, V41). Pure logic: fixed clock via
 * request times, no Android dependencies.
 */
class EveningPlannerTest {
    private val start = Instant.parse("2026-12-13T20:30:00Z").toEpochMilli()

    private fun item(
        id: String,
        minutes: Int,
        format: String = "video",
        priority: Int = 0,
        remainingMinutes: Int? = null,
        bytesAvailable: Boolean = true,
        kind: EveningPlanner.Kind = EveningPlanner.Kind.ON_DEMAND,
        fixedStartEpochMs: Long? = null,
    ) = EveningPlanner.PlanItem(
        id = id,
        format = format,
        durationMs = minutes * 60_000L,
        remainingMs = remainingMinutes?.let { it * 60_000L },
        bytesAvailable = bytesAvailable,
        kind = kind,
        fixedStartEpochMs = fixedStartEpochMs,
        priority = priority,
    )

    @Test
    fun `V19 three hours with breaks trims optional slot or reports shortfall`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 180,
                    breakMinutes = 5,
                    breakEveryMinutes = 60,
                    items =
                        listOf(
                            item("essay", 20, priority = 1),
                            item("film", 81, priority = 3),
                            item("retro", 29, priority = 1),
                            item("comedy", 45, priority = 2),
                            item("ambient", 5, priority = 0),
                        ),
                ),
            )
        val totalMinutes =
            plan.slots.sumOf { (it.endEpochMs - it.startEpochMs) / 60_000 }
        // Breaks are taken before items that cross the hourly mark; the item that
        // then no longer fits (retro, in priority order) is trimmed by name — never
        // a silent 185-minute plan, and the tiny ambient closer still fits after it.
        assertThat(plan.shortfallMinutes).isEqualTo(0)
        assertThat(totalMinutes).isAtMost(180L)
        assertThat(plan.trimmedIds).containsExactly("retro")
        assertThat(plan.slots.map { it.itemId }).contains("ambient")
    }

    @Test
    fun `V41 transitions are reserved by shortening flexible slots before confirmation`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 120,
                    breakMinutes = 5,
                    breakEveryMinutes = 40,
                    items =
                        listOf(
                            item("a", 40, priority = 3),
                            item("b", 40, priority = 2),
                            item("c", 40, priority = 1),
                        ),
                ),
            )
        // 120 minutes of media + breaks every 40 minutes cannot fit a 120 budget:
        // lowest-priority flexible item is trimmed, remainder fits.
        assertThat(plan.shortfallMinutes).isEqualTo(0)
        assertThat(plan.slots.sumOf { it.endEpochMs - it.startEpochMs }).isAtMost(120L * 60_000L)
        assertThat(plan.trimmedIds).containsExactly("c")
    }

    @Test
    fun `V20 missing bytes offline is unavailable never promised`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 120,
                    offlineOnly = true,
                    items = listOf(item("film", 90), item("essay", 30, bytesAvailable = false)),
                ),
            )
        assertThat(plan.slots.map { it.itemId }).containsExactly("film")
        assertThat(plan.unavailable).containsExactly(
            EveningPlanner.Unavailable("essay", "bytes unavailable offline"),
        )
    }

    @Test
    fun `V21 fixed slot across DST keeps absolute duration without overlap`() {
        val zone = ZoneId.of("America/New_York")
        val fixedStart =
            Instant.parse("2026-03-08T05:30:00Z").toEpochMilli() // 00:30 EST, spring-forward night
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = fixedStart - 30 * 60_000L,
                    budgetMinutes = 240,
                    items =
                        listOf(
                            item("before", 30, priority = 1),
                            item(
                                "live",
                                90,
                                kind = EveningPlanner.Kind.LIVE_FIXED,
                                fixedStartEpochMs = fixedStart,
                            ),
                            item("after", 60, priority = 1),
                        ),
                ),
            )
        val live = plan.slots.single { it.itemId == "live" }
        assertThat(live.endEpochMs - live.startEpochMs).isEqualTo(90L * 60_000L)
        // Local wall-clock end reads 03:00 EDT (the 02:00 hour does not exist).
        assertThat(Instant.ofEpochMilli(live.endEpochMs).atZone(zone).hour).isEqualTo(3)
        val sorted = plan.slots.sortedBy { it.startEpochMs }
        for (i in 1 until sorted.size) {
            assertThat(sorted[i].startEpochMs).isAtLeast(sorted[i - 1].endEpochMs)
        }
        assertThat(plan.shortfallMinutes).isEqualTo(0)
    }

    @Test
    fun `V22 planner is pure and emits no watch events`() {
        val request =
            EveningPlanner.PlanRequest(
                startEpochMs = start,
                budgetMinutes = 60,
                items = listOf(item("a", 30), item("b", 30)),
            )
        val first = EveningPlanner.plan(request)
        val second = EveningPlanner.plan(request)
        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `V23 offline guide keeps verified local items and marks remote unavailable`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 180,
                    offlineOnly = true,
                    items =
                        listOf(
                            item("local-film", 90, priority = 2),
                            item("remote-essay", 38, bytesAvailable = false),
                            item("local-short", 12, priority = 1),
                        ),
                ),
            )
        assertThat(plan.slots.map { it.itemId }).containsExactly("local-film", "local-short").inOrder()
        assertThat(plan.unavailable.map { it.itemId }).containsExactly("remote-essay")
    }

    @Test
    fun `quota preset guarantees small-format representation against volume`() {
        val items =
            (1..50).map { item("yt$it", 10, format = "youtube", priority = it) } +
                listOf(item("film1", 60, format = "cinema", priority = 1), item("film2", 60, format = "cinema", priority = 1))
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 240,
                    quotaByFormat = mapOf("cinema" to 0.5, "youtube" to 0.5),
                    items = items,
                ),
            )
        val cinemaMinutes =
            plan.slots.filter { it.itemId.startsWith("film") }.sumOf { it.endEpochMs - it.startEpochMs }
        assertThat(cinemaMinutes).isEqualTo(120L * 60_000L)
    }

    @Test
    fun `unknown duration is reported unavailable in strict budgets`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 60,
                    items =
                        listOf(
                            EveningPlanner.PlanItem(id = "mystery", format = "video", durationMs = null),
                            item("known", 30),
                        ),
                ),
            )
        assertThat(plan.slots.map { it.itemId }).containsExactly("known")
        assertThat(plan.unavailable.map { it.itemId }).containsExactly("mystery")
    }

    @Test
    fun `flexible items fill the gap before a reserved live slot`() {
        // Reviewer case: fixed live [30,60), a 50min (priority 2), b 30min (priority 1), 120 budget.
        // Old cursor-only loop jumped a past the fixed slot and trimmed b; gap-aware backfill
        // places b in [0,30) and a in [60,110) with nothing trimmed.
        val fixedStart = start + 30 * 60_000L
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 120,
                    items =
                        listOf(
                            item("live", 30, format = "live", kind = EveningPlanner.Kind.LIVE_FIXED, fixedStartEpochMs = fixedStart),
                            item("a", 50, priority = 2),
                            item("b", 30, priority = 1),
                        ),
                ),
            )
        assertThat(plan.trimmedIds).isEmpty()
        val byId = plan.slots.associateBy { it.itemId }
        assertThat(byId.getValue("b").startEpochMs).isEqualTo(start)
        assertThat(byId.getValue("live").startEpochMs).isEqualTo(fixedStart)
        assertThat(byId.getValue("a").startEpochMs).isEqualTo(fixedStart + 30 * 60_000L)
        val sorted = plan.slots.sortedBy { it.startEpochMs }
        for (i in 1 until sorted.size) {
            assertThat(sorted[i].startEpochMs).isAtLeast(sorted[i - 1].endEpochMs)
        }
        assertThat(plan.shortfallMinutes).isEqualTo(0)
    }

    @Test
    fun `fixed slots outside the window and overlapping fixed slots are reported`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 60,
                    items =
                        listOf(
                            item("early", 10, kind = EveningPlanner.Kind.LIVE_FIXED, fixedStartEpochMs = start - 30 * 60_000L),
                            item("first", 40, kind = EveningPlanner.Kind.LIVE_FIXED, fixedStartEpochMs = start + 10 * 60_000L),
                            item("overlap", 20, kind = EveningPlanner.Kind.LIVE_FIXED, fixedStartEpochMs = start + 20 * 60_000L),
                        ),
                ),
            )
        assertThat(plan.slots.map { it.itemId }).containsExactly("first")
        assertThat(plan.unavailable.map { it.itemId }).containsExactly("early", "overlap").inOrder()
    }

    @Test
    fun `must include items are never trimmed and overrun reported as shortfall`() {
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 30,
                    mustIncludeIds = setOf("long"),
                    items = listOf(item("short", 20), item("long", 45)),
                ),
            )
        assertThat(plan.slots.map { it.itemId }).contains("long")
        assertThat(plan.trimmedIds).containsExactly("short")
        assertThat(plan.shortfallMinutes).isEqualTo(15)
    }

    @Test
    fun `invalid break schedule and reserved break item are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            EveningPlanner.PlanRequest(startEpochMs = start, budgetMinutes = 60, breakEveryMinutes = 0, items = emptyList())
        }
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 60,
                    items = listOf(item("weird", 10, kind = EveningPlanner.Kind.BREAK), item("ok", 10)),
                ),
            )
        assertThat(plan.slots.map { it.itemId }).containsExactly("ok")
        assertThat(plan.unavailable.map { it.itemId }).containsExactly("weird")
    }

    @Test
    fun `break never lands at the start before any media when gap-filling`() {
        // budget 100, break 5 every 30, fixed [30,60), a 35 (prio 2), b 25 (prio 1):
        // gap-fill places b at the window start without a leading break; a's break
        // sits chronologically after media.
        val fixedStart = start + 30 * 60_000L
        val plan =
            EveningPlanner.plan(
                EveningPlanner.PlanRequest(
                    startEpochMs = start,
                    budgetMinutes = 100,
                    breakMinutes = 5,
                    breakEveryMinutes = 30,
                    items =
                        listOf(
                            item("live", 30, format = "live", kind = EveningPlanner.Kind.LIVE_FIXED, fixedStartEpochMs = fixedStart),
                            item("a", 35, priority = 2),
                            item("b", 25, priority = 1),
                        ),
                ),
            )
        val sorted = plan.slots.sortedBy { it.startEpochMs }
        assertThat(sorted.first().kind).isNotEqualTo(EveningPlanner.Kind.BREAK)
        assertThat(sorted.first().itemId).isEqualTo("b")
        assertThat(sorted.first().startEpochMs).isEqualTo(start)
        val breaks = sorted.filter { it.kind == EveningPlanner.Kind.BREAK }
        // With no media chronologically before the gap-filled item, the leading break is dropped.
        for (brk in breaks) {
            val mediaBefore = sorted.any { it.kind != EveningPlanner.Kind.BREAK && it.endEpochMs <= brk.startEpochMs }
            assertThat(mediaBefore).isTrue()
        }
        assertThat(plan.shortfallMinutes).isEqualTo(0)
    }
}
