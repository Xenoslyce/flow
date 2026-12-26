package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.music.model.MusicTrack
import java.time.ZoneId

/**
 * What the brain remembers around one song, for the radio's "your listening" lane: the songs
 * played right after it ([after]) and in the same sittings ([with]), each strongest first, the
 * songs this hour of the day keeps coming back to ([thisHour]), and [songs], every remembered song
 * those lists and the lane's other links (same year, a shared word, a cover's colours) draw from.
 * [seed] is the starting song with what the brain knows of it (its year, its album) filled in.
 * Fork: from the monthly ledger too, [monthTops] (a month's most played song, with that month),
 * [lastYear] (played in this month last year) and [faded] (played often, not for a while).
 */
data class MusicWildPool(
    val seed: MusicTrack,
    val songs: List<MusicTrack>,
    val after: List<String>,
    val with: List<String>,
    val thisHour: List<String>,
    val monthTops: Map<String, String> = emptyMap(),
    val lastYear: List<String> = emptyList(),
    val faded: List<String> = emptyList(),
)

/** Reads [MusicWildPool]'s ids from the brain; the engine turns them into songs. Must run with the engine's lock held. */
internal object MusicBrainWild {
    /** The ids for one pool: links first, then the most alive of everything else, up to [limit] songs. */
    data class Ids(
        val songs: List<String>,
        val after: List<String>,
        val with: List<String>,
        val thisHour: List<String>,
        val monthTops: Map<String, String> = emptyMap(),
        val lastYear: List<String> = emptyList(),
        val faded: List<String> = emptyList(),
    )

    /** Fork: the pool for [seed], its [songs] and [ids]' links. */
    fun pool(
        seed: MusicTrack,
        songs: List<MusicTrack>,
        ids: Ids,
    ) = MusicWildPool(seed, songs, ids.after, ids.with, ids.thisHour, ids.monthTops, ids.lastYear, ids.faded)

    fun ids(
        brain: MusicBrain,
        ledger: MusicStatsLedger,
        seedId: String,
        nowMs: Long,
        limit: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Ids {
        val playable = { id: String -> id != seedId && usable(brain, id, nowMs) }
        val after = strongest(brain.trackTransitions, "$seedId|") { it.substringAfter('|') }.filter(playable)
        val with =
            strongest(brain.trackCooc, "") { key ->
                val (a, b) = key.split('|', limit = 2).let { it.first() to it.getOrElse(1) { "" } }
                when (seedId) {
                    a -> b
                    b -> a
                    else -> null
                }
            }.filter(playable)
        val thisHour = MusicLocalShelves.timeOfDayRotation(brain, nowMs, HOUR_LIMIT).filter(playable)
        val rested = { id: String -> playable(id) && nowMs - (brain.trackPlays[id]?.maxOrNull() ?: nowMs) >= MusicWildLedger.RESTED_MS }
        val monthTops = MusicWildLedger.monthTops(ledger, nowMs, zone).filterKeys(rested)
        val lastYear = MusicWildLedger.lastYear(ledger, nowMs, zone).filter(rested).take(HISTORY_LIMIT)
        val faded = MusicWildLedger.faded(brain, ledger, nowMs).filter(playable).take(HISTORY_LIMIT)
        val linked =
            LinkedHashSet<String>().apply {
                addAll(after)
                addAll(with)
                addAll(thisHour)
                addAll(monthTops.keys)
                addAll(lastYear)
                addAll(faded)
            }
        val rest =
            brain.trackPlays.keys
                .asSequence()
                .filter { it !in linked && playable(it) }
                .map { it to MusicBrainRanker.baseLevelActivation(brain, it, nowMs) }
                .sortedByDescending { it.second }
                .take((limit - linked.size).coerceAtLeast(0))
                .map { it.first }
        return Ids((linked + rest).filter { it in brain.trackMeta }, after, with, thisHour, monthTops, lastYear, faded)
    }

    /** A song the radio may bring back: one the listener has played, not resting, not by an artist they turned away, and not heard in the last little while. */
    private fun usable(
        brain: MusicBrain,
        trackId: String,
        nowMs: Long,
    ): Boolean {
        val meta = brain.trackMeta[trackId] ?: return false
        val lastPlay = brain.trackPlays[trackId]?.maxOrNull() ?: return false
        return nowMs - lastPlay >= RECENT_MS &&
            !MusicBrainSkips.isRested(brain, trackId, nowMs) &&
            !brain.isArtistBlocked(meta.artistKey) &&
            !MusicBrainRanker.isInDislikeCooldown(brain, meta.artistKey, nowMs)
    }

    /** The other song in each key of [weights] that [other] reads out, strongest first. */
    private fun strongest(
        weights: Map<String, Double>,
        prefix: String,
        other: (String) -> String?,
    ): List<String> =
        weights.entries
            .asSequence()
            .filter { it.key.startsWith(prefix) }
            .mapNotNull { (key, weight) -> other(key)?.takeIf { it.isNotEmpty() }?.let { it to weight } }
            .sortedByDescending { it.second }
            .take(LINK_LIMIT)
            .map { it.first }
            .toList()

    private const val LINK_LIMIT = 40
    private const val HOUR_LIMIT = 40
    private const val HISTORY_LIMIT = 20

    /** A song heard in the last hour and a half is still in the ear; the radio leaves it be. */
    private const val RECENT_MS = 90 * 60 * 1000L
}
