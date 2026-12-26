package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.player.dj.FlowDjLines
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioMonths
import io.github.aedev.flow.player.radio.RadioNote
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/** Fork (Milestone 2): the history reasons the radio's listening lane adds, and the DJ saying them in more than one way. */
class MusicWildLedgerTest {
    private val zone = ZoneOffset.UTC
    private val now = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val day = 24L * 60 * 60 * 1000

    private fun ledger(vararg months: Pair<String, Map<String, Int>>) =
        MusicStatsLedger().apply {
            for ((key, plays) in months) this.months[key] = MonthListening().apply { trackPlays.putAll(plays) }
        }

    @Test
    fun `a month's top song needs a clear lead, and this month never counts`() {
        val tops =
            MusicWildLedger.monthTops(
                ledger(
                    "2026-12" to mapOf("now" to 30),
                    "2026-03" to mapOf("march" to 9, "other" to 4),
                    "2026-02" to mapOf("tie" to 5, "tied" to 5),
                    "2026-01" to mapOf("quiet" to 2),
                    "2025-11" to mapOf("march" to 12),
                ),
                now,
                zone,
            )

        assertThat(tops).containsExactly("march", "2026-03")
    }

    @Test
    fun `last year means this calendar month a year ago, most played first`() {
        val ids = MusicWildLedger.lastYear(ledger("2025-12" to mapOf("a" to 2, "b" to 7), "2025-11" to mapOf("c" to 9)), now, zone)

        assertThat(ids).containsExactly("b", "a").inOrder()
    }

    @Test
    fun `a faded song was played often and has rested two months`() {
        val brain =
            MusicBrain().apply {
                trackPlays["faded"] = mutableListOf(now - 90 * day)
                trackPlays["recent"] = mutableListOf(now - 3 * day)
                trackPlays["rare"] = mutableListOf(now - 120 * day)
            }
        val ids = MusicWildLedger.faded(brain, ledger("2026-06" to mapOf("faded" to 9, "recent" to 20, "rare" to 2)), now)

        assertThat(ids).containsExactly("faded")
    }

    @Test
    fun `months read as a person says them`() {
        assertThat(RadioMonths.name("2026-03", now, zone, Locale.ENGLISH)).isEqualTo("March")
        assertThat(RadioMonths.name("2025-03", now, zone, Locale.ENGLISH)).isEqualTo("March 2025")
        assertThat(RadioMonths.name("junk", now, zone, Locale.ENGLISH)).isEqualTo("junk")
    }

    @Test
    fun `breaks vary with their seed, stay the same for one seed, and say every reason the radio has`() {
        val why = RadioWhy(RadioLane.LISTENING, RadioSignal.PLAYED_AFTER, "Faceshopping", note = RadioNote.NEW_TO_YOU)
        val breaks = (1..40).map { FlowDjLines.lines("Faceshopping", "SOPHIE", "Lemonade", "SOPHIE", why, seed = it).map { s -> s.res } }

        assertThat(breaks.toSet().size).isGreaterThan(4)
        assertThat(FlowDjLines.lines("A", "B", "C", "D", why, seed = 7)).isEqualTo(FlowDjLines.lines("A", "B", "C", "D", why, seed = 7))
        // The link and the song's own note are both said.
        assertThat(FlowDjLines.lines("", "", "Lemonade", "SOPHIE", why)).hasSize(3)
        for (signal in listOf(RadioSignal.LAST_YEAR, RadioSignal.FADED, RadioSignal.COVER_COLOUR, RadioSignal.RADIO)) {
            val lines = FlowDjLines.lines("", "", "Lemonade", "SOPHIE", RadioWhy(RadioLane.LISTENING, signal, "Faceshopping"))
            assertThat(lines).hasSize(2)
        }
        val run = FlowDjLines.lines("", "", "Lemonade", "SOPHIE", why, newRun = 3)
        assertThat(run.last().plural).isTrue()
        assertThat(run.last().args).containsExactly(3)
    }
}
