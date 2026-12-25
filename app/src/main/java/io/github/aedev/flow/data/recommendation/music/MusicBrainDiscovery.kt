package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.utils.foldForSearch
import kotlin.math.ln
import kotlin.random.Random
import io.github.aedev.flow.data.music.model.musicArtistKey as artistNameKey

/** A dormant track whose imported history says it was once replayed heavily. */
data class ForgottenObsessionTrack(
    val track: MusicTrack,
    val history: MusicTrackHistory,
)

internal data class ForgottenObsessionPick(
    val trackId: String,
    val history: MusicTrackHistory,
)

/**
 * Pure selection for the two history-driven Music discoveries. Both read only the resident brain —
 * zero network — and treat missing metadata or unmatched songs as absent rather than inventing ids.
 */
internal object MusicBrainDiscovery {
    private const val DAY_MS = 86_400_000L
    private const val MONTH_MS = 30 * DAY_MS
    private const val BASE_TITLE_WEIGHT = 0.05
    private val BracketGroup = Regex("""\s*[(\[][^)\]]*[)\]]""")

    /** The last " - " part of a title only: "Artist - Song - 2011 Remaster" gives "2011 Remaster", never "Song - 2011 Remaster". */
    private val TrailingSegment = Regex("""\s+-\s+((?:(?!\s-\s).)+)$""")

    /** Words that make a version its own song even beside a remaster or clean marker: "Live at Wembley / 2017 Remaster". */
    private val DistinctVersion = Regex("""(?i)\b(live|remix|acoustic|demo|instrumental|unplugged|cover)\b""")
    private val VersionMarker =
        Regex(
            """(?i)\b(remaster(?:ed)?|mono|stereo|radio edit|single version|album version|explicit|clean|deluxe|bonus track|reissue|anniversary|original recording|original mix)\b""",
        )
    private val NonWord = Regex("""[^\p{L}\p{N}]+""")

    fun forgottenObsessions(
        brain: MusicBrain,
        nowMs: Long,
        limit: Int,
    ): List<ForgottenObsessionPick> {
        if (limit <= 0) return emptyList()
        val staleBefore = nowMs - MusicBrainParams.HISTORY_OBSESSION_STALE_MS
        val hidden = MusicBrainLearn.hiddenArtistKeys(brain, nowMs)
        val candidates = ArrayList<Candidate>()
        val trackIds = HashSet<String>(brain.trackHistory.size + brain.trackPlays.size)
        trackIds.addAll(brain.trackHistory.keys)
        trackIds.addAll(brain.trackPlays.keys)
        for (trackId in trackIds) {
            // A song marked Not interested, or skipped until rested, stays out like it does on every other shelf.
            if (MusicBrainSkips.isRested(brain, trackId, nowMs)) continue
            val history = historyOf(brain, trackId) ?: continue
            if (history.plays < MusicBrainParams.HISTORY_OBSESSION_MIN_PLAYS) continue
            if (history.lastPlayedMs <= 0L || history.lastPlayedMs >= staleBefore) continue
            val meta = brain.trackMeta[trackId] ?: brain.historyMeta[trackId] ?: continue
            if (meta.title.isBlank() || meta.artist.isBlank()) continue
            if (meta.artistKey in hidden || meta.artist.trim().lowercase() in hidden) continue
            if (brain.isArtistBlocked(meta.artistKey)) continue
            if (MusicBrainRanker.isInDislikeCooldown(brain, meta.artistKey, nowMs)) continue
            val latestRingPlay = brain.trackPlays[trackId]?.maxOrNull() ?: 0L
            if (latestRingPlay >= staleBefore) continue
            val effectiveHistory =
                if (latestRingPlay > history.lastPlayedMs) history.copy(lastPlayedMs = latestRingPlay) else history
            candidates +=
                Candidate(
                    trackId = trackId,
                    meta = meta,
                    history = effectiveHistory,
                    score = forgottenScore(brain, meta, effectiveHistory),
                )
        }
        val ordered =
            candidates.sortedWith(
                compareByDescending<Candidate> { it.score }
                    .thenBy { it.history?.lastPlayedMs ?: 0L }
                    .thenBy { it.trackId },
            )
        val seenVersions = HashSet<String>()
        val picked = ArrayList<ForgottenObsessionPick>(limit)
        for (candidate in ordered) {
            if (!seenVersions.add(versionKey(candidate.meta))) continue
            val history = candidate.history ?: continue
            picked += ForgottenObsessionPick(candidate.trackId, history)
            if (picked.size >= limit) break
        }
        return picked
    }

    fun surprisePick(
        brain: MusicBrain,
        nowMs: Long,
        avoidIds: Set<String>,
        random: Random,
    ): String? {
        val hidden = MusicBrainLearn.hiddenArtistKeys(brain, nowMs)
        val candidates = ArrayList<Candidate>()
        for ((trackId, meta) in brain.trackMeta) {
            if (trackId.isBlank() || meta.title.isBlank() || meta.artist.isBlank()) continue
            if (MusicBrainSkips.isRested(brain, trackId, nowMs)) continue
            if (meta.artistKey in hidden || meta.artist.trim().lowercase() in hidden) continue
            if (brain.isArtistBlocked(meta.artistKey)) continue
            if (MusicBrainRanker.isInDislikeCooldown(brain, meta.artistKey, nowMs)) continue
            val history = historyOf(brain, trackId)
            candidates +=
                Candidate(
                    trackId = trackId,
                    meta = meta,
                    history = history,
                    score = surpriseScore(brain, meta, history, nowMs),
                )
        }
        if (candidates.isEmpty()) return null
        val fresh = candidates.filter { it.trackId !in avoidIds && !isRecentlyPlayed(brain, it, nowMs) }
        val notAvoided = candidates.filter { it.trackId !in avoidIds }
        val pool = fresh.ifEmpty { notAvoided }.ifEmpty { candidates }
        val ranked =
            pool
                .sortedWith(
                    compareByDescending<Candidate> { it.score }
                        .thenBy { it.history?.lastPlayedMs ?: 0L }
                        .thenBy { it.trackId },
                ).take(MusicBrainParams.SURPRISE_POOL)
        val totalWeight = ranked.sumOf { it.score.coerceAtLeast(BASE_TITLE_WEIGHT) }
        if (totalWeight <= 0.0) return ranked.first().trackId
        var roll = random.nextDouble() * totalWeight
        for (candidate in ranked) {
            roll -= candidate.score.coerceAtLeast(BASE_TITLE_WEIGHT)
            if (roll <= 0.0) return candidate.trackId
        }
        return ranked.last().trackId
    }

    internal fun surpriseScore(
        brain: MusicBrain,
        meta: MusicTrackMeta,
        history: MusicTrackHistory?,
        nowMs: Long,
    ): Double {
        val affinity = (brain.artistAffinity[meta.artistKey]?.score ?: 0.0).coerceIn(0.0, 1.0)
        val plays = history?.plays ?: 0
        val historyWeight = ln(1.0 + plays) * 0.12
        val burstWeight =
            if (history != null && history.burstStartMs > 0L) {
                ln(1.0 + history.burstPlays.coerceAtMost(plays)) * 0.04
            } else {
                0.0
            }
        val dormant =
            history
                ?.lastPlayedMs
                ?.takeIf { it > 0L && nowMs - it > MusicBrainParams.HISTORY_OBSESSION_STALE_MS }
                ?.let { last ->
                    val ageMonths = ((nowMs - last - MusicBrainParams.HISTORY_OBSESSION_STALE_MS) / MONTH_MS.toDouble()).coerceIn(0.0, 1.0)
                    0.15 + 0.15 * ageMonths
                } ?: 0.0
        val lowRotation = 1.0 - (brain.recentRotation[meta.artistKey] ?: 0.0).coerceIn(0.0, 1.0)
        return 0.55 * affinity + historyWeight + burstWeight + dormant + 0.10 * lowRotation
    }

    /**
     * Summaries persisted by current imports, or for brains and replay payloads written before
     * history existed, the latest-ring summary those imports already left behind. With both, the
     * count is never below the ring's: plays Flow heard itself, which an import skips as already
     * known, live only in the ring, so the summary alone can undercount a real favourite. The burst
     * stays the summary's, which saw every imported play and not only the ring's last few.
     */
    internal fun historyOf(
        brain: MusicBrain,
        trackId: String,
    ): MusicTrackHistory? {
        val summary = brain.trackHistory[trackId]?.takeIf { it.plays > 0 }
        val ring = historyFromRing(brain.trackPlays[trackId])
        if (summary == null || ring == null) return summary ?: ring
        return summary.copy(plays = maxOf(summary.plays, ring.plays))
    }

    internal fun historyFromRing(stamps: List<Long>?): MusicTrackHistory? {
        if (stamps.isNullOrEmpty()) return null
        val sorted = stamps.filter { it > 0L }.sorted()
        if (sorted.isEmpty()) return null
        var burstPlays = 0
        var burstStartMs = 0L
        var left = 0
        for (right in sorted.indices) {
            while (sorted[right] - sorted[left] > MusicBrainParams.HISTORY_BURST_WINDOW_MS) left++
            val count = right - left + 1
            if (count > burstPlays) {
                burstPlays = count
                burstStartMs = sorted[left]
            }
        }
        return MusicTrackHistory(
            plays = sorted.size,
            firstPlayedMs = sorted.first(),
            lastPlayedMs = sorted.last(),
            burstPlays = burstPlays,
            burstStartMs = burstStartMs,
        )
    }

    private fun forgottenScore(
        brain: MusicBrain,
        meta: MusicTrackMeta,
        history: MusicTrackHistory,
    ): Double {
        val plays = history.plays.toDouble()
        val burst = if (history.burstStartMs > 0L) history.burstPlays.coerceIn(0, history.plays) else 0
        val burstWeight = burst.toDouble() * 1.25
        val concentrated = if (burst >= 2 && burst * 2 >= history.plays) 0.75 else 0.0
        val affinity = (brain.artistAffinity[meta.artistKey]?.score ?: 0.0).coerceIn(0.0, 1.0) * 0.5
        return plays + burstWeight + concentrated + affinity
    }

    private fun isRecentlyPlayed(
        brain: MusicBrain,
        candidate: Candidate,
        nowMs: Long,
    ): Boolean {
        val cutoff = nowMs - MusicBrainParams.SURPRISE_RECENT_MS
        if (candidate.history?.lastPlayedMs?.let { it >= cutoff } == true) return true
        return brain.trackPlays[candidate.trackId]?.any { it >= cutoff } == true
    }

    /** Collapse clear reissue/remaster titles for the same artist; live/remix versions stay distinct. */
    internal fun versionKey(meta: MusicTrackMeta): String {
        var title = meta.title.trim()
        TrailingSegment.find(title)?.let { match ->
            if (isVersionMarker(match.groupValues[1])) title = title.substring(0, match.range.first).trim()
        }
        title =
            BracketGroup
                .replace(title) { match -> if (isVersionMarker(match.value)) "" else match.value }
                .trim()
        val artist = artistNameKey(meta.artist.ifBlank { meta.artistKey })
        var folded = title.foldForSearch()
        if (artist.isNotEmpty() && folded.startsWith("$artist - ")) folded = folded.removePrefix("$artist - ")
        return artist + '\u0001' + folded.replace(NonWord, " ").trim()
    }

    private fun isVersionMarker(text: String): Boolean = VersionMarker.containsMatchIn(text) && !DistinctVersion.containsMatchIn(text)

    private data class Candidate(
        val trackId: String,
        val meta: MusicTrackMeta,
        val history: MusicTrackHistory?,
        val score: Double,
    )
}
