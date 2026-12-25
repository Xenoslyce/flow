/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import java.time.Instant
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.pow

/** Minimal projection of a candidate for ranking. */
data class MusicRankInput(
    val trackId: String,
    val artistKey: String,
    val genre: String? = null,
    val albumKey: String? = null,
    val year: Int = 0,
    /** Platform view count, only used to keep wild picks from being unlistenable noise. */
    val views: Long = 0,
    /** Artist and title as scrobbled, to recall imported plays that never got an id (fork, Milestone 2 A0). */
    val songKey: String = "",
)

/** Per-surface term weights. Surfaces not listed fall through to the balanced default. */
internal data class MusicSurfaceWeights(
    val fam: Double,
    val act: Double,
    val rot: Double,
    val prox: Double,
    val cooc: Double,
    val ctx: Double,
    val discovery: Double,
    val album: Double = 0.0,
    val fresh: Double = 0.0,
    /** Fork (Milestone 2, A2): how strongly "what you usually play after the last song" leads, on its own rather than inside [cooc]. */
    val trans: Double = 0.0,
)

/**
 * Pure read-side scoring and sequencing. Takes a [MusicBrain] and a candidate
 * list, returns a permutation of indices. A cold brain is a stable pass-through.
 */
internal object MusicBrainRanker {
    const val SURFACE_QUICK_PICKS = "quick_picks"
    const val SURFACE_HEAVY_ROTATION = "heavy_rotation"
    const val SURFACE_RADIO = "radio"
    const val SURFACE_SIMILAR = "similar"
    const val SURFACE_DISCOVER = "discover"
    const val SURFACE_DAILY_DISCOVER = "daily_discover"

    fun squash(x: Double): Double = x / (1 + x)

    /** A track's own genre as rank inputs carry it: folded like learned genre keys, blank is unknown. */
    fun rankGenre(genre: String?): String? = genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** Log-scaled reach, 0 for unknown. Never a ranking term on its own. */
    fun reach(views: Long): Double =
        if (views <= 0) {
            0.0
        } else {
            (ln(1.0 + views) / ln(1.0 + MusicBrainParams.REACH_REFERENCE_VIEWS)).coerceIn(0.0, 1.0)
        }

    /**
     * Release-year recency for discovery lanes: 1.0 for the current year, halving
     * every [MusicBrainParams.RECENCY_HALF_LIFE_YEARS]. An unknown year is neither
     * rewarded nor punished.
     */
    fun freshnessScore(
        year: Int,
        nowMs: Long,
    ): Double {
        if (year <= 0) return MusicBrainParams.RECENCY_UNKNOWN
        val currentYear = Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).year
        val age = (currentYear - year).coerceAtLeast(0)
        return 0.5.pow(age / MusicBrainParams.RECENCY_HALF_LIFE_YEARS)
    }

    /**
     * ACT-R base-level activation: ln(Σ dtᵢ^-d) over the play-timestamp ring,
     * clamped at 0 so one stale play never reads as heavy rotation.
     */
    fun baseLevelActivation(
        brain: MusicBrain,
        trackId: String,
        nowMs: Long,
    ): Double {
        val stamps = brain.trackPlays[trackId] ?: return 0.0
        var sum = 0.0
        for (ts in stamps) {
            val dtHours = ((nowMs - ts) / 3_600_000.0).coerceAtLeast(MusicBrainParams.ACT_DT_FLOOR_HOURS)
            sum += dtHours.pow(-MusicBrainParams.ACT_DECAY)
        }
        if (sum <= 0.0) return 0.0
        return maxOf(ln(sum), 0.0)
    }

    internal fun surfaceWeights(surface: String): MusicSurfaceWeights =
        when (surface) {
            SURFACE_QUICK_PICKS, SURFACE_HEAVY_ROTATION -> {
                MusicSurfaceWeights(
                    fam = 0.50,
                    act = 0.35,
                    rot = 0.25,
                    prox = 0.10,
                    cooc = 0.15,
                    ctx = 0.15,
                    discovery = 0.05,
                    album = 0.08,
                )
            }

            SURFACE_RADIO -> {
                MusicSurfaceWeights(
                    fam = 0.35,
                    act = 0.20,
                    rot = 0.20,
                    prox = 0.15,
                    cooc = 0.25,
                    ctx = 0.20,
                    discovery = 0.25,
                    album = 0.06,
                    // Replay of real listening (#45): the song that followed the last one predicts the next far better than
                    // artist familiarity or play recency (Recall@10 0.221 against 0.026 for activation alone).
                    trans = 0.60,
                )
            }

            SURFACE_SIMILAR, SURFACE_DISCOVER, SURFACE_DAILY_DISCOVER -> {
                MusicSurfaceWeights(
                    fam = 0.15,
                    act = 0.05,
                    rot = 0.10,
                    prox = 0.20,
                    cooc = 0.20,
                    ctx = 0.08,
                    discovery = 0.60,
                    album = 0.04,
                    fresh = if (surface == SURFACE_SIMILAR) 0.0 else 0.08,
                )
            }

            else -> {
                MusicSurfaceWeights(
                    fam = 0.35,
                    act = 0.20,
                    rot = 0.20,
                    prox = 0.15,
                    cooc = 0.15,
                    ctx = 0.12,
                    discovery = 0.20,
                    album = 0.05,
                )
            }
        }

    fun trackCoocScore(
        brain: MusicBrain,
        trackId: String,
        anchors: List<String>,
    ): Double {
        if (trackId.isEmpty() || anchors.isEmpty() || brain.trackCooc.isEmpty()) return 0.0
        var best = 0.0
        for (anchor in anchors) {
            if (anchor.isEmpty() || anchor == trackId) continue
            val w = brain.trackCooc[musicPairKey(trackId, anchor)] ?: continue
            best = maxOf(best, squash(w))
        }
        return best
    }

    /**
     * Directed successor strength: how often the candidate actually followed an
     * anchor in a session. The only signal here that knows play ORDER, which is
     * what the large services train a sequence model to learn.
     */
    fun transitionScore(
        brain: MusicBrain,
        trackId: String,
        anchors: List<String>,
    ): Double {
        if (trackId.isEmpty() || anchors.isEmpty() || brain.trackTransitions.isEmpty()) return 0.0
        var best = 0.0
        for (anchor in anchors) {
            if (anchor.isEmpty() || anchor == trackId) continue
            val w = brain.trackTransitions[musicTransitionKey(anchor, trackId)] ?: continue
            best = maxOf(best, squash(w))
        }
        return best
    }

    fun coocScore(
        brain: MusicBrain,
        artistKey: String,
        anchors: List<String>,
    ): Double {
        if (artistKey.isEmpty() || brain.artistCooc.isEmpty()) return 0.0
        var best = 0.0
        for (anchor in anchors) {
            if (anchor == artistKey) continue
            val w = brain.artistCooc[musicPairKey(artistKey, anchor)] ?: continue
            best = maxOf(best, squash(w))
        }
        return best
    }

    /** Time-of-day fit: purely additive, never a filter, damped when the bucket is thin. */
    fun contextScore(
        brain: MusicBrain,
        bucket: MusicTimeBucket,
        genre: String?,
    ): Double {
        if (genre.isNullOrBlank()) return 0.0
        val hist = brain.timeBuckets[bucket] ?: return 0.0
        val total = hist.values.sum()
        if (total <= 0.0) return 0.0
        val share = (hist[genre] ?: 0.0) / total
        val confidence = total / (total + MusicBrainParams.CONTEXT_CONFIDENCE_K)
        return share * confidence
    }

    fun isInDislikeCooldown(
        brain: MusicBrain,
        artistKey: String,
        nowMs: Long,
    ): Boolean {
        val ts = brain.dislikedArtists[artistKey] ?: return false
        return nowMs - ts < MusicBrainParams.DISLIKE_COOLDOWN_MS
    }

    private fun scoreCandidate(
        brain: MusicBrain,
        input: MusicRankInput,
        w: MusicSurfaceWeights,
        anchors: List<String>,
        trackAnchors: List<String>,
        bucket: MusicTimeBucket,
        nowMs: Long,
        recall: ImportedRecall,
    ): Double {
        val artist = input.artistKey
        val fam = brain.artistAffinity[artist]?.score ?: 0.0
        val act = squash(maxOf(baseLevelActivation(brain, input.trackId, nowMs), recall.index.activation(input.songKey, nowMs)))
        val transition =
            maxOf(transitionScore(brain, input.trackId, trackAnchors), recall.index.transition(recall.anchorKey, input.songKey))
        val rot = (brain.recentRotation[artist] ?: 0.0).coerceIn(0.0, 1.0)
        val prox = (input.genre?.let { brain.genreAffinity[it] } ?: 0.0).coerceIn(0.0, 1.0)
        // Song co-listening is the stronger of the two when both exist: it is the
        // same signal at the resolution the user actually complained about.
        val cooc =
            maxOf(
                coocScore(brain, artist, anchors),
                trackCoocScore(brain, input.trackId, trackAnchors) * 0.5,
                transition * 0.75,
            )
        val ctx = contextScore(brain, bucket, input.genre)
        val album = (input.albumKey?.let { brain.albumAffinity[it] } ?: 0.0).coerceIn(0.0, 1.0)
        val fresh = w.fresh * freshnessScore(input.year, nowMs)
        val novel = if (artist.isEmpty() || artist in brain.seenArtists) 0.0 else 1.0
        val discovery = w.discovery * novel * brain.discoveryAppetite
        // A wild pick is supposed to be unknown, not unlistenable. Reach only
        // lifts it inside its own bucket, so it cannot buy familiarity.
        val wildReach =
            if (novel > 0.0 && !isTasteAdjacent(brain, input, anchors)) {
                reach(input.views) * MusicBrainParams.WILD_REACH_WEIGHT
            } else {
                0.0
            }

        val trans = w.trans * transition
        val base =
            w.fam * fam + w.act * act + w.rot * rot + w.prox * prox +
                w.cooc * cooc + w.ctx * ctx + w.album * album + fresh + discovery + wildReach + trans
        val cooldown = if (isInDislikeCooldown(brain, artist, nowMs)) MusicBrainParams.DISLIKE_COOLDOWN_MULTIPLIER else 1.0
        return base * cooldown
    }

    /** KNOWN / FRESH / WILD for one candidate. An unattributed artist is never counted as wild. */
    fun pickKind(
        brain: MusicBrain,
        input: MusicRankInput,
        anchors: List<String>,
    ): MusicPickKind {
        val artist = input.artistKey
        if (artist.isEmpty() || artist in brain.seenArtists || (brain.artistAffinity[artist]?.plays ?: 0) > 0) {
            return MusicPickKind.KNOWN
        }
        return if (isTasteAdjacent(brain, input, anchors)) MusicPickKind.FRESH else MusicPickKind.WILD
    }

    /** How strongly a surface follows the listener's blend instead of its own target. */
    private fun blendStrength(surface: String): Double =
        when (surface) {
            SURFACE_DISCOVER, SURFACE_DAILY_DISCOVER -> 1.0
            SURFACE_RADIO -> 0.70
            else -> 0.50
        }

    /** A novel artist only counts as discovery (not noise) when adjacent to existing taste. */
    fun isTasteAdjacent(
        brain: MusicBrain,
        input: MusicRankInput,
        anchors: List<String>,
    ): Boolean =
        coocScore(brain, input.artistKey, anchors) > 0.0 ||
            (input.genre?.let { brain.genreAffinity[it] } ?: 0.0) > MusicBrainParams.ADJACENT_GENRE_THRESHOLD

    /**
     * Tidal's published discovery rules, applied only to discovery lanes: a song
     * played twice in 12 days or an artist played three times in six weeks is not a
     * discovery, familiar artists are capped at a fifth of the shelf, and a mix
     * carries one song per artist before it repeats one. Nothing is dropped; the
     * surplus sinks, so a thin lane still fills.
     */
    private fun discoveryOrder(
        brain: MusicBrain,
        order: List<Int>,
        inputs: List<MusicRankInput>,
        nowMs: Long,
        capFamiliar: Boolean,
    ): List<Int> {
        if (order.size <= 1) return order
        val trackSince = nowMs - MusicBrainParams.REPEAT_TRACK_WINDOW_MS
        val artistSince = nowMs - MusicBrainParams.REPEAT_ARTIST_WINDOW_MS
        val artistPlays = recentArtistPlays(brain, inputs, artistSince)

        val fresh = ArrayList<Int>(order.size)
        val stale = ArrayList<Int>()
        for (idx in order) {
            val input = inputs[idx]
            val trackPlays = brain.trackPlays[input.trackId].orEmpty().count { it >= trackSince }
            val artistRepeats = artistPlays[input.artistKey] ?: 0
            if (trackPlays >= MusicBrainParams.REPEAT_TRACK_PLAYS ||
                artistRepeats >= MusicBrainParams.REPEAT_ARTIST_PLAYS
            ) {
                stale.add(idx)
            } else {
                fresh.add(idx)
            }
        }

        if (!capFamiliar) return onePerArtist(fresh, inputs) + stale

        val familiarCap = (fresh.size * MusicBrainParams.DISCOVER_FAMILIAR_SHARE).toInt()
        var familiarKept = 0
        val head = ArrayList<Int>(fresh.size)
        val demoted = ArrayList<Int>()
        for (idx in fresh) {
            if (inputs[idx].artistKey.isNotEmpty() && inputs[idx].artistKey in brain.seenArtists) {
                if (familiarKept >= familiarCap) {
                    demoted.add(idx)
                    continue
                }
                familiarKept++
            }
            head.add(idx)
        }
        return onePerArtist(head, inputs) + demoted + stale
    }

    /** One track per artist up front; the surplus follows in score order rather than being lost. */
    private fun onePerArtist(
        order: List<Int>,
        inputs: List<MusicRankInput>,
    ): List<Int> {
        val seen = HashSet<String>()
        val kept = ArrayList<Int>(order.size)
        val overflow = ArrayList<Int>()
        for (idx in order) {
            val artist = inputs[idx].artistKey
            if (artist.isEmpty() || seen.add(artist)) kept.add(idx) else overflow.add(idx)
        }
        return kept + overflow
    }

    private fun recentArtistPlays(
        brain: MusicBrain,
        inputs: List<MusicRankInput>,
        sinceMs: Long,
    ): Map<String, Int> {
        val wanted = inputs.mapNotNullTo(HashSet<String>()) { it.artistKey.takeIf { key -> key.isNotEmpty() } }
        if (wanted.isEmpty()) return emptyMap()
        val counts = HashMap<String, Int>()
        for ((trackId, stamps) in brain.trackPlays) {
            val artist = brain.trackMeta[trackId]?.artistKey ?: continue
            if (artist !in wanted) continue
            val recent = stamps.count { it >= sinceMs }
            if (recent > 0) counts[artist] = (counts[artist] ?: 0) + recent
        }
        return counts
    }

    /**
     * The full pipeline: score → hard-drop blocked → sink dislike-cooldowns to the
     * end → compose to the surface's novelty target → discovery guardrails on
     * discovery lanes → spread long same-artist runs.
     */
    fun rank(
        brain: MusicBrain,
        inputs: List<MusicRankInput>,
        surface: String,
        nowMs: Long,
        trackAnchors: List<String> = emptyList(),
        recall: ImportedRecall = ImportedRecall.NONE,
    ): List<Int> {
        // A song taking a break is absent from every ordering, single-candidate
        // surfaces included, exactly like a blocked artist is.
        val alive =
            inputs.indices.filterNot {
                MusicBrainSkips.isRested(brain, inputs[it].trackId, nowMs) || brain.isArtistBlocked(inputs[it].artistKey)
            }
        if (alive.size <= 1) return alive

        val w = surfaceWeights(surface)
        val bucket = MusicTimeBucket.fromTimestamp(nowMs)
        val anchors = brain.topArtists(MusicBrainParams.COOC_ANCHOR_ARTISTS).map { it.first }

        val scores = inputs.map { scoreCandidate(brain, it, w, anchors, trackAnchors, bucket, nowMs, recall) }.toMutableList()
        if (surface == SURFACE_RADIO && brain.radioSkipStreak >= 2 && brain.lastSkippedArtistKey.isNotEmpty()) {
            inputs.indices.forEach { idx ->
                if (inputs[idx].artistKey == brain.lastSkippedArtistKey) scores[idx] *= 0.5
            }
        }
        val order = alive.sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it })

        // What just played stays available but goes behind everything else: a shelf
        // leading with the song you heard ten minutes ago is the classic bad feed.
        val (recent, current) =
            if (surface == SURFACE_HEAVY_ROTATION) {
                emptyList<Int>() to order
            } else {
                order.partition { playedRecently(brain, inputs[it].trackId, nowMs) }
            }
        val (suppressed, primary) = current.partition { isInDislikeCooldown(brain, inputs[it].artistKey, nowMs) }

        // A lane that keeps serving skips gets safer: its novelty target falls,
        // without touching what the user thinks of any artist it happened to play.
        // Scaling every score instead would be order-preserving and change nothing.
        val laneMiss = (brain.laneMiss[surface] ?: 0.0).coerceIn(0.0, MusicBrainParams.LANE_MISS_CAP)
        val target =
            if (surface == SURFACE_RADIO) {
                MusicBlendMix.radioNoveltyTarget(brain.discoveryAppetite, brain.radioSkipStreak, laneMiss)
            } else {
                (MusicBlendMix.surfaceTargetNovelty(surface, brain.discoveryAppetite) - laneMiss * 0.5)
                    .coerceIn(MusicBrainParams.NOVELTY_MIN, MusicBrainParams.NOVELTY_MAX)
            }
        val novel = primary.filter { inputs[it].artistKey.isNotEmpty() && inputs[it].artistKey !in brain.seenArtists }.toSet()
        val adjacent = primary.filter { it in novel && isTasteAdjacent(brain, inputs[it], anchors) }.toSet()
        val blend = brain.userBlend()
        val composed =
            if (blend == null) {
                composeToRatio(primary, novel, adjacent, target)
            } else {
                val strength = blendStrength(surface)
                val discovery = (target * (1.0 - strength) + blend.discovery * strength).coerceIn(0.0, 1.0)
                val kinds = primary.associateWith { pickKind(brain, inputs[it], anchors) }
                MusicBlendMix.composeBlend(primary, kinds, MusicBlendMix.blendRatios(discovery, blend.wild))
            }
        val sequenced =
            if (surface == SURFACE_DISCOVER || surface == SURFACE_DAILY_DISCOVER) {
                // An explicit blend owns the familiarity budget; the repeat windows
                // and the one-song-per-artist rule still apply.
                discoveryOrder(brain, composed, inputs, nowMs, capFamiliar = blend == null)
            } else {
                composed
            }

        val maxRun =
            if (surface == SURFACE_RADIO) {
                MusicBrainParams.RADIO_MAX_CONSECUTIVE_ARTIST
            } else {
                MusicBrainParams.MAX_CONSECUTIVE_ARTIST
            }
        // Spreading only ever sees the requested picks. A cooldown track appended
        // after it stays at the end instead of being pulled up to break a run.
        return spreadArtists(sequenced, inputs, maxRun) + suppressed + recent
    }

    private fun playedRecently(
        brain: MusicBrain,
        trackId: String,
        nowMs: Long,
    ): Boolean {
        val last = brain.trackPlays[trackId]?.maxOrNull() ?: return false
        return nowMs - last < MusicBrainParams.SESSION_REPEAT_WINDOW_MS
    }

    /** Interleave familiar and novel picks toward the target ratio, adjacent novelty first. */
    internal fun composeToRatio(
        order: List<Int>,
        novel: Set<Int>,
        adjacent: Set<Int>,
        target: Double,
    ): List<Int> {
        val novelQueue = ArrayDeque(order.filter { it in novel && it in adjacent } + order.filter { it in novel && it !in adjacent })
        val familiarQueue = ArrayDeque(order.filter { it !in novel })
        val result = ArrayList<Int>(order.size)
        var novelCount = 0.0
        repeat(order.size) {
            val wantNovel =
                when {
                    novelQueue.isEmpty() -> false
                    familiarQueue.isEmpty() -> true
                    else -> (novelCount + 0.5) / (result.size + 1.0) < target
                }
            if (wantNovel) {
                result.add(novelQueue.removeFirst())
                novelCount += 1.0
            } else {
                result.add(familiarQueue.removeFirst())
            }
        }
        return result
    }

    /**
     * Break same-artist runs longer than [maxRun]. Short runs are GOOD for music
     * shelves (album blocks) — only long ones get broken, and only when a
     * different-artist candidate actually exists further down. [previousArtist]
     * seeds the run so a batch appended after an existing queue also avoids a
     * same-artist seam at the boundary. Unknown artists (empty key) never count
     * as a run — two unattributed tracks are not evidence of repetition.
     */
    internal fun spreadArtists(
        order: List<Int>,
        inputs: List<MusicRankInput>,
        maxRun: Int = MusicBrainParams.MAX_CONSECUTIVE_ARTIST,
        previousArtist: String? = null,
    ): List<Int> {
        val remaining = ArrayDeque(order)
        val result = ArrayList<Int>(order.size)
        var lastArtist: String? = previousArtist?.takeIf { it.isNotEmpty() }
        var run = if (lastArtist != null) maxRun else 0
        while (remaining.isNotEmpty()) {
            var pos = 0
            if (run >= maxRun && !lastArtist.isNullOrEmpty()) {
                val alt = remaining.indexOfFirst { inputs[it].artistKey != lastArtist }
                if (alt >= 0) pos = alt
            }
            val idx = remaining.removeAt(pos)
            val artist = inputs[idx].artistKey
            if (artist.isNotEmpty() && artist == lastArtist) {
                run += 1
            } else {
                run = 1
                lastArtist = artist
            }
            result.add(idx)
        }
        return result
    }
}
