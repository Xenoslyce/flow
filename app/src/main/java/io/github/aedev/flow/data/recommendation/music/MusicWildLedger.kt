package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.stats.LedgerTime
import java.time.ZoneId

/**
 * Fork (Milestone 2): links for the radio's "your listening" lane read off the monthly ledger, each one a fact the
 * listener's own plays show: a past month's clear most played song, a song played in this month last year, and a
 * song played often that has rested a couple of months. Reasons a big service rarely says out loud, which recap
 * features (Spotify's Wrapped, Last.fm's monthly charts) show are the ones people like seeing again.
 */
internal object MusicWildLedger {
    /** A song comes back through a month link only after resting this long, so the reason is news. */
    const val RESTED_MS = 14L * DAY_MS

    /** Plays that make a song one the listener played often. */
    const val FADED_MIN_PLAYS = 8

    /** How long an often played song has to rest to count as faded. */
    const val FADED_AFTER_MS = 60L * DAY_MS

    /** Plays a month's top song needs, so a quiet month's single play isn't called a favourite. */
    const val TOP_MIN_PLAYS = 3

    /**
     * Each id that was a past month's clear most played song (at least [TOP_MIN_PLAYS] plays, more than the next song,
     * copies of one song counted together), with the newest such month as "2026-03".
     */
    fun monthTops(
        ledger: MusicStatsLedger,
        nowMs: Long,
        zone: ZoneId,
    ): Map<String, String> {
        val current = LedgerTime.at(nowMs, zone).monthKey
        val out = LinkedHashMap<String, String>()
        for ((month, listening) in ledger.months.entries.sortedByDescending { it.key }) {
            if (month >= current) continue
            val bySong = HashMap<String, Int>()
            val idOf = HashMap<String, Pair<String, Int>>()
            for ((id, count) in listening.trackPlays) {
                if (count <= 0) continue
                val song = listening.trackSongs[id]?.takeIf(String::isNotEmpty) ?: id
                bySong.merge(song, count, Int::plus)
                val best = idOf[song]
                if (best == null || count > best.second) idOf[song] = id to count
            }
            val ranked = bySong.entries.sortedByDescending { it.value }
            val top = ranked.firstOrNull() ?: continue
            if (top.value < TOP_MIN_PLAYS || (ranked.getOrNull(1)?.value ?: 0) >= top.value) continue
            out.putIfAbsent(idOf.getValue(top.key).first, month)
        }
        return out
    }

    /** The ids played in this calendar month a year ago, most played first. */
    fun lastYear(
        ledger: MusicStatsLedger,
        nowMs: Long,
        zone: ZoneId,
    ): List<String> {
        val key = LedgerTime.at(nowMs, zone).monthKey
        val year = key.substringBefore('-').toIntOrNull() ?: return emptyList()
        val listening = ledger.months["${year - 1}-${key.substringAfter('-')}"] ?: return emptyList()
        return listening.trackPlays.entries
            .filter { it.value > 0 }
            .sortedByDescending { it.value }
            .map { it.key }
    }

    /** The ids played at least [FADED_MIN_PLAYS] times whose newest play is [FADED_AFTER_MS] old, most played first. */
    fun faded(
        brain: MusicBrain,
        ledger: MusicStatsLedger,
        nowMs: Long,
    ): List<String> {
        val plays = HashMap<String, Int>()
        for (listening in ledger.months.values) {
            for ((id, count) in listening.trackPlays) if (count > 0) plays.merge(id, count, Int::plus)
        }
        return brain.trackPlays.entries
            .mapNotNull { (id, stamps) ->
                val last = stamps.maxOrNull() ?: return@mapNotNull null
                val count = maxOf(plays[id] ?: 0, stamps.size)
                (id to count).takeIf { count >= FADED_MIN_PLAYS && nowMs - last >= FADED_AFTER_MS }
            }.sortedByDescending { it.second }
            .map { it.first }
    }
}

private const val DAY_MS = 24L * 60 * 60 * 1000
