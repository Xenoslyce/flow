/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music.eval

import io.github.aedev.flow.data.recommendation.music.MusicAffinity
import io.github.aedev.flow.data.recommendation.music.MusicBlendMix
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainLearn
import io.github.aedev.flow.data.recommendation.music.MusicBrainMixes
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.data.recommendation.music.MusicBrainSkips
import io.github.aedev.flow.data.recommendation.music.MusicPickKind
import io.github.aedev.flow.data.recommendation.music.MusicRankInput
import io.github.aedev.flow.data.recommendation.music.MusicSignal
import io.github.aedev.flow.data.recommendation.music.MusicSkipVerdict
import io.github.aedev.flow.data.recommendation.music.musicPairKey
import io.github.aedev.flow.data.recommendation.music.musicTransitionKey
import kotlin.math.abs

/**
 * Offline benchmark over the real learn + rank pipeline with music-native
 * metrics — some deliberately the INVERSE of the video engine's: surfacing a
 * loved track again is a success here, not a repetition bug.
 */
internal object MusicBenchmark {
    private const val COMFORT_ARTISTS = 4
    private const val TRACKS_PER_COMFORT_ARTIST = 5
    private const val NOVEL_ARTISTS = 30
    private const val TRAINING_DAYS = 25
    private const val LISTENS_PER_DAY = 6
    private const val TOP_K = 10

    data class SurfaceMetrics(
        val hitRate: Double,
        val discoveryRate: Double,
        val maxArtistRun: Int,
    )

    data class SkipChecks(
        val coldSkipLeavesArtistCold: Boolean,
        val warmSkipRestsOnlyTheSong: Boolean,
        val fatigueRestsWithoutPenalty: Boolean,
        val thirdSkipStartsCooldown: Boolean,
        val laneMissAccumulates: Boolean,
        val coldStartMixAppears: Boolean,
    )

    data class DiscoveryChecks(
        val repeatedSongSinks: Boolean,
        val familiarShareCapped: Boolean,
        val oneSongPerArtistUpFront: Boolean,
        val successorBeatsStranger: Boolean,
    )

    data class BlendChecks(
        val ratiosHold: Boolean,
        val wildOnlyWhenAsked: Boolean,
        val wildSurfacesEarly: Boolean,
        val starvationKeepsAll: Boolean,
    )

    data class SessionChecks(
        val recentSongSinks: Boolean,
        val onRepeatKeepsRecent: Boolean,
        val wildReachBreaksTies: Boolean,
    )

    data class Result(
        val brain: MusicBrain,
        val heldoutRelistens: Set<String>,
        val quickPicks: SurfaceMetrics,
        val discover: SurfaceMetrics,
        val coldPassthroughHolds: Boolean,
        val blockedLeaks: Int,
        val skipChecks: SkipChecks,
        val discoveryChecks: DiscoveryChecks,
        val blendChecks: BlendChecks,
        val sessionChecks: SessionChecks,
    )

    private fun comfortTrackId(
        artist: Int,
        track: Int,
    ) = "c${artist}t$track"

    private fun signal(
        trackId: String,
        artistKey: String,
        pct: Double = 1.0,
    ) = MusicSignal(
        trackId = trackId,
        artistKey = artistKey,
        artistDisplay = artistKey.removePrefix("UC"),
        percentPlayed = pct,
        title = "Track $trackId",
        thumbnail = "",
    )

    /** Comfort-listener persona: a few artists on heavy rotation, sessions that co-listen them. */
    fun trainBrain(now: Long): MusicBrain {
        val brain = MusicBrain()
        var lastCounted: String? = null
        val dayMs = 86_400_000L
        val start = now - TRAINING_DAYS.toLong() * dayMs

        var tick = 0
        for (day in 0 until TRAINING_DAYS) {
            for (listen in 0 until LISTENS_PER_DAY) {
                val artistIdx = tick % COMFORT_ARTISTS
                // The first two tracks of artist 0 are the "on repeat" favorites.
                val trackIdx = if (artistIdx == 0) tick % 2 else tick % TRACKS_PER_COMFORT_ARTIST
                val artistKey = "UCcomf$artistIdx"
                val trackId = comfortTrackId(artistIdx, trackIdx)
                val ts = start + day * dayMs + listen * 600_000L
                val sig = signal(trackId, artistKey)
                val counted =
                    MusicBrainLearn.applyMusicSignal(
                        brain,
                        sig,
                        MusicBrainLearn.newlyCrossed(0.0, sig.percentPlayed),
                        ts,
                        lastCounted?.takeIf { it != artistKey },
                    )
                if (counted) lastCounted = artistKey
                tick++
            }
        }
        return brain
    }

    fun candidatePool(): List<MusicRankInput> {
        val comfort =
            (0 until COMFORT_ARTISTS).flatMap { a ->
                (0 until 3).map { t -> MusicRankInput(comfortTrackId(a, t), "UCcomf$a") }
            }
        val novel = (0 until NOVEL_ARTISTS).map { MusicRankInput("n$it", "UCnov$it") }
        return comfort + novel
    }

    private fun maxArtistRun(
        order: List<Int>,
        pool: List<MusicRankInput>,
    ): Int {
        var run = 1
        var maxRun = 1
        for (i in 1 until order.size) {
            run = if (pool[order[i]].artistKey == pool[order[i - 1]].artistKey) run + 1 else 1
            maxRun = maxOf(maxRun, run)
        }
        return maxRun
    }

    private fun surfaceMetrics(
        brain: MusicBrain,
        pool: List<MusicRankInput>,
        surface: String,
        heldout: Set<String>,
        now: Long,
    ): SurfaceMetrics {
        val order = MusicBrainRanker.rank(brain, pool, surface, now)
        val topK = order.take(TOP_K)
        val hits = topK.count { pool[it].trackId in heldout }
        val discovery = topK.count { pool[it].artistKey !in brain.seenArtists }
        return SurfaceMetrics(
            hitRate = hits.toDouble() / heldout.size,
            discoveryRate = discovery.toDouble() / TOP_K,
            maxArtistRun = maxArtistRun(order, pool),
        )
    }

    /**
     * Skip-verdict behaviour over the same trained persona, on a separate brain so
     * the block checks below cannot leak into it.
     */
    private fun skipChecks(now: Long): SkipChecks {
        val brain = trainBrain(now)
        val quickPicks = MusicBrainRanker.SURFACE_QUICK_PICKS

        val cold = MusicBrainSkips.apply(brain, "coldSong", "UCcold", 0.08, quickPicks, now)
        val coldOk =
            cold.verdict == MusicSkipVerdict.COLD_SKIP &&
                "UCcold" !in brain.artistAffinity &&
                !MusicBrainSkips.isRested(brain, "coldSong", now) &&
                (brain.laneMiss[quickPicks] ?: 0.0) > 0.0

        val scoreBefore = brain.artistAffinity["UCcomf0"]?.score ?: 0.0
        val playsBefore = brain.artistAffinity["UCcomf0"]?.plays ?: 0

        val warm = MusicBrainSkips.apply(brain, comfortTrackId(0, 2), "UCcomf0", 0.10, lane = null, nowMs = now)
        val warmOk =
            warm.verdict == MusicSkipVerdict.WARM_SKIP &&
                MusicBrainSkips.isRested(brain, comfortTrackId(0, 2), now) &&
                brain.artistAffinity["UCcomf0"]?.score == scoreBefore &&
                brain.artistAffinity["UCcomf0"]?.plays == playsBefore

        val fatigue = MusicBrainSkips.apply(brain, comfortTrackId(0, 0), "UCcomf0", 0.05, lane = null, nowMs = now)
        val fatigueOk =
            fatigue.verdict == MusicSkipVerdict.FATIGUE &&
                brain.artistAffinity["UCcomf0"]?.score == scoreBefore &&
                MusicBrainSkips.isRested(brain, comfortTrackId(0, 0), now)

        MusicBrainSkips.apply(brain, comfortTrackId(0, 3), "UCcomf0", 0.10, lane = null, nowMs = now)
        val third = MusicBrainSkips.apply(brain, comfortTrackId(0, 4), "UCcomf0", 0.10, lane = null, nowMs = now)
        val aversionOk =
            third.verdict == MusicSkipVerdict.AVERSION &&
                MusicBrainRanker.isInDislikeCooldown(brain, "UCcomf0", now)

        val solo = MusicBrain()
        val soloSignal = signal("solo1", "UCsolo")
        MusicBrainLearn.applyMusicSignal(solo, soloSignal, MusicBrainLearn.newlyCrossed(0.0, 1.0), now, coArtist = null)
        val soloMixes = MusicBrainMixes.dailyMixes(solo, now, 3)
        val coldMixOk = soloMixes.isNotEmpty() && soloMixes.first().seedTrackIds.contains("solo1")

        return SkipChecks(
            coldSkipLeavesArtistCold = coldOk,
            warmSkipRestsOnlyTheSong = warmOk,
            fatigueRestsWithoutPenalty = fatigueOk,
            thirdSkipStartsCooldown = aversionOk,
            laneMissAccumulates = (brain.laneMiss[quickPicks] ?: 0.0) >= 0.25,
            coldStartMixAppears = coldMixOk,
        )
    }

    /** Tidal's published discovery rules and the ordered-transition stand-in, over fixed pools. */
    private fun discoveryChecks(now: Long): DiscoveryChecks {
        val discover = MusicBrainRanker.SURFACE_DISCOVER

        val repeatBrain = MusicBrain()
        repeatBrain.artistAffinity["UCclock"] = MusicAffinity(plays = 12, score = 0.9, lastPlayed = now)
        repeatBrain.seenArtists.add("UCclock")
        repeatBrain.trackPlays["repeat"] = mutableListOf(now - 86_400_000L, now - 2 * 86_400_000L)
        val repeatPool =
            (0 until 6).map { MusicRankInput("fresh$it", "UCfresh$it") } +
                MusicRankInput("repeat", "UCclock")
        val repeatSinks = MusicBrainRanker.rank(repeatBrain, repeatPool, discover, now).last() == repeatPool.lastIndex

        val familiarBrain = MusicBrain()
        (0 until 5).forEach {
            familiarBrain.artistAffinity["UCknown$it"] = MusicAffinity(plays = 8, score = 0.9, lastPlayed = now)
            familiarBrain.seenArtists.add("UCknown$it")
        }
        val familiarPool =
            (0 until 5).map { MusicRankInput("k$it", "UCknown$it") } +
                (0 until 15).map { MusicRankInput("u$it", "UCunknown$it") }
        val familiarOrder = MusicBrainRanker.rank(familiarBrain, familiarPool, discover, now)
        val familiarInShelf = familiarOrder.take(16).count { familiarPool[it].artistKey in familiarBrain.seenArtists }
        val familiarShareCapped = familiarInShelf <= 4

        val oneBrain = MusicBrain()
        oneBrain.artistAffinity["UCone"] = MusicAffinity(plays = 10, score = 0.9, lastPlayed = now)
        oneBrain.seenArtists.add("UCone")
        val onePool = (0 until 4).map { MusicRankInput("a$it", "UCone") } + MusicRankInput("b", "UCother")
        val oneOrder = MusicBrainRanker.rank(oneBrain, onePool, discover, now)
        val oneSongPerArtistUpFront =
            oneOrder.take(2).map { onePool[it].artistKey }.toSet() == setOf("UCone", "UCother")

        val sequenceBrain = MusicBrain()
        listOf("UCx", "UCy").forEach {
            sequenceBrain.artistAffinity[it] = MusicAffinity(plays = 10, score = 0.8, lastPlayed = now)
            sequenceBrain.seenArtists.add(it)
        }
        sequenceBrain.trackTransitions[musicTransitionKey("anchor", "successor")] = 4.0
        val sequencePool = listOf(MusicRankInput("stranger", "UCy"), MusicRankInput("successor", "UCx"))
        val sequenceOrder =
            MusicBrainRanker.rank(
                sequenceBrain,
                sequencePool,
                MusicBrainRanker.SURFACE_QUICK_PICKS,
                now,
                trackAnchors = listOf("anchor"),
            )
        val successorBeatsStranger = sequenceOrder.first() == 1

        return DiscoveryChecks(
            repeatedSongSinks = repeatSinks,
            familiarShareCapped = familiarShareCapped,
            oneSongPerArtistUpFront = oneSongPerArtistUpFront,
            successorBeatsStranger = successorBeatsStranger,
        )
    }

    /** Known / fresh / wild mixing, with and without curveballs, on a fixed three-bucket pool. */
    private fun blendChecks(now: Long): BlendChecks {
        val known = (0 until 20).map { "UCknown$it" }
        val fresh = (0 until 10).map { "UCfresh$it" }
        val wild = (0 until 10).map { "UCwild$it" }
        val brain = MusicBrain()
        known.forEach {
            brain.artistAffinity[it] = MusicAffinity(plays = 8, score = 0.9, lastPlayed = now)
            brain.seenArtists.add(it)
        }
        fresh.forEach { brain.artistCooc[musicPairKey(known[0], it)] = 3.0 }
        val pool =
            known.map { MusicRankInput(it, it) } +
                fresh.map { MusicRankInput(it, it) } +
                wild.map { MusicRankInput(it, it) }
        val kinds = pool.map { MusicBrainRanker.pickKind(brain, it, listOf(known[0])) }

        val blended =
            MusicBlendMix.composeBlend(
                pool.indices.toList(),
                kinds.withIndex().associate { it.index to it.value },
                MusicBlendMix.blendRatios(0.5, 0.5),
            )
        val counts = IntArray(3)
        blended.forEach { counts[kinds[it].ordinal]++ }
        val ratiosHold = abs(counts[0] - 20) <= 1 && abs(counts[1] - 10) <= 1 && abs(counts[2] - 10) <= 1

        brain.blendDiscovery = 0.9
        brain.blendWild = 0.0
        val noWildOrder = MusicBrainRanker.rank(brain, pool, MusicBrainRanker.SURFACE_DISCOVER, now)
        // Zero-share buckets are filler at the tail, never served ahead of a requested kind.
        val noWild = noWildOrder.take(known.size + fresh.size).none { kinds[it] == MusicPickKind.WILD }

        brain.blendWild = 1.0
        val wildOrder = MusicBrainRanker.rank(brain, pool, MusicBrainRanker.SURFACE_DISCOVER, now)
        val wildOnly =
            wildOrder.take(10).none { kinds[it] == MusicPickKind.FRESH } &&
                wildOrder.count { kinds[it] == MusicPickKind.WILD } == 10
        val wildEarly = wildOrder.take(10).count { kinds[it] == MusicPickKind.WILD } >= 3

        val knownOnly = MusicBrain()
        known.forEach {
            knownOnly.artistAffinity[it] = MusicAffinity(plays = 8, score = 0.9, lastPlayed = now)
            knownOnly.seenArtists.add(it)
        }
        knownOnly.blendDiscovery = 1.0
        knownOnly.blendWild = 1.0
        val knownPool = known.map { MusicRankInput(it, it) }
        val keepsAll =
            MusicBrainRanker.rank(knownOnly, knownPool, MusicBrainRanker.SURFACE_DISCOVER, now).size == knownPool.size

        return BlendChecks(
            ratiosHold = ratiosHold,
            wildOnlyWhenAsked = noWild && wildOnly,
            wildSurfacesEarly = wildEarly,
            starvationKeepsAll = keepsAll,
        )
    }

    /** No just-heard songs on generated shelves, On Repeat exempt, and reach inside the wild bucket. */
    private fun sessionChecks(now: Long): SessionChecks {
        val brain = MusicBrain()
        brain.artistAffinity["UCa"] = MusicAffinity(plays = 10, score = 0.9, lastPlayed = now)
        brain.seenArtists.add("UCa")
        brain.trackPlays["recent"] = mutableListOf(now - 10 * 60 * 1000L)
        val pool =
            listOf(
                MusicRankInput("recent", "UCa"),
                MusicRankInput("b", "UCb"),
                MusicRankInput("c", "UCc"),
            )
        val shelf = MusicBrainRanker.rank(brain, pool, MusicBrainRanker.SURFACE_QUICK_PICKS, now)
        val recentSongSinks = shelf.last() == 0

        val repeat = MusicBrainRanker.rank(brain, pool, MusicBrainRanker.SURFACE_HEAVY_ROTATION, now)
        val onRepeatKeepsRecent = repeat.first() == 0

        val reachBrain = MusicBrain()
        reachBrain.artistAffinity["UCanchor"] = MusicAffinity(plays = 10, score = 0.9, lastPlayed = now)
        reachBrain.seenArtists.add("UCanchor")
        val reachPool =
            listOf(
                MusicRankInput("quiet", "UCquiet", views = 100),
                MusicRankInput("loud", "UCloud", views = 5_000_000),
            )
        val reachOrder = MusicBrainRanker.rank(reachBrain, reachPool, MusicBrainRanker.SURFACE_QUICK_PICKS, now)
        val wildReachBreaksTies = reachOrder.first() == 1

        return SessionChecks(
            recentSongSinks = recentSongSinks,
            onRepeatKeepsRecent = onRepeatKeepsRecent,
            wildReachBreaksTies = wildReachBreaksTies,
        )
    }

    fun run(now: Long = System.currentTimeMillis()): Result {
        val brain = trainBrain(now)
        val pool = candidatePool()

        // The relisten set the ranker should keep surfacing: the persona's two
        // by-construction favorites (every play of artist 0 lands on these).
        val heldout = setOf(comfortTrackId(0, 0), comfortTrackId(0, 1))

        val quickPicks = surfaceMetrics(brain, pool, MusicBrainRanker.SURFACE_QUICK_PICKS, heldout, now)
        val discover = surfaceMetrics(brain, pool, MusicBrainRanker.SURFACE_DISCOVER, heldout, now)

        // Pass-through is guaranteed modulo the artist-spread rule (which applies on
        // every brain, desktop included) — so judge it on a pool with no 3-in-a-row artist.
        val interleaved =
            (0 until 3).flatMap { t ->
                (0 until COMFORT_ARTISTS).map { a -> MusicRankInput(comfortTrackId(a, t), "UCcomf$a") }
            } + (0 until NOVEL_ARTISTS).map { MusicRankInput("n$it", "UCnov$it") }
        val cold = MusicBrainRanker.rank(MusicBrain(), interleaved, MusicBrainRanker.SURFACE_QUICK_PICKS, now)
        val coldHolds = cold == interleaved.indices.toList()

        MusicBrainLearn.blockArtist(brain, "UCcomf1")
        val afterBlock = MusicBrainRanker.rank(brain, pool, MusicBrainRanker.SURFACE_QUICK_PICKS, now)
        val blockedLeaks = afterBlock.count { pool[it].artistKey == "UCcomf1" }

        return Result(
            brain = brain,
            heldoutRelistens = heldout,
            quickPicks = quickPicks,
            discover = discover,
            coldPassthroughHolds = coldHolds,
            blockedLeaks = blockedLeaks,
            skipChecks = skipChecks(now),
            discoveryChecks = discoveryChecks(now),
            blendChecks = blendChecks(now),
            sessionChecks = sessionChecks(now),
        )
    }

    fun renderReport(r: Result): String =
        buildString {
            appendLine("═══ Music Benchmark ═══")
            appendLine("trainedPlays=${r.brain.totalPlays}  artists=${r.brain.artistAffinity.size}  cooc=${r.brain.artistCooc.size}")
            appendLine("heldout relistens        = ${r.heldoutRelistens.sorted()}")
            appendLine("quick_picks hitRate@10   = %.3f".format(r.quickPicks.hitRate))
            appendLine("quick_picks discovery    = %.3f".format(r.quickPicks.discoveryRate))
            appendLine("quick_picks maxRun       = ${r.quickPicks.maxArtistRun}")
            appendLine("discover hitRate@10      = %.3f".format(r.discover.hitRate))
            appendLine("discover discovery       = %.3f".format(r.discover.discoveryRate))
            appendLine("discover maxRun          = ${r.discover.maxArtistRun}")
            appendLine("cold passthrough         = ${r.coldPassthroughHolds}")
            appendLine("blocked leaks            = ${r.blockedLeaks}")
            appendLine("discoveryAppetite        = %.3f".format(r.brain.discoveryAppetite))
            appendLine("cold skip keeps artist cold = ${r.skipChecks.coldSkipLeavesArtistCold}")
            appendLine("warm skip rests song only  = ${r.skipChecks.warmSkipRestsOnlyTheSong}")
            appendLine("fatigue rests, no penalty   = ${r.skipChecks.fatigueRestsWithoutPenalty}")
            appendLine("third skip starts cooldown  = ${r.skipChecks.thirdSkipStartsCooldown}")
            appendLine("lane miss accumulates       = ${r.skipChecks.laneMissAccumulates}")
            appendLine("cold start mix appears      = ${r.skipChecks.coldStartMixAppears}")
            appendLine("discover repeat sinks       = ${r.discoveryChecks.repeatedSongSinks}")
            appendLine("discover familiar capped    = ${r.discoveryChecks.familiarShareCapped}")
            appendLine("discover one per artist     = ${r.discoveryChecks.oneSongPerArtistUpFront}")
            appendLine("successor beats stranger    = ${r.discoveryChecks.successorBeatsStranger}")
            appendLine("blend ratios hold           = ${r.blendChecks.ratiosHold}")
            appendLine("wild only when asked        = ${r.blendChecks.wildOnlyWhenAsked}")
            appendLine("wild surfaces early         = ${r.blendChecks.wildSurfacesEarly}")
            appendLine("blend starvation keeps all  = ${r.blendChecks.starvationKeepsAll}")
            appendLine("recent song sinks         = ${r.sessionChecks.recentSongSinks}")
            appendLine("on repeat keeps recent    = ${r.sessionChecks.onRepeatKeepsRecent}")
            appendLine("wild reach breaks ties    = ${r.sessionChecks.wildReachBreaksTies}")
        }
}
