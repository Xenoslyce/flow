package io.github.aedev.flow.player.radio

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Fork (Milestone 2): a ledger month ("2026-03") as a person says it, for radio reasons and the DJ. */
internal object RadioMonths {
    /** "March" within the last twelve months, else "March 2025"; the key itself if it isn't one. */
    fun name(
        monthKey: String,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val month = runCatching { YearMonth.parse(monthKey) }.getOrNull() ?: return monthKey
        val now = YearMonth.from(Instant.ofEpochMilli(nowMs).atZone(zone))
        val name = month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
        return if (month.isAfter(now.minusMonths(MONTHS_WITHOUT_YEAR))) name else "$name ${month.year}"
    }

    private const val MONTHS_WITHOUT_YEAR = 12L
}
