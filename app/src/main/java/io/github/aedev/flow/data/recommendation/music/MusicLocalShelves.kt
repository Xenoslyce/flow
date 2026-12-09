/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

/** The shelves built from the brain's own memory alone, with no network: On Repeat, Rediscover and the hour's rotation. */
internal object MusicLocalShelves {
    /**
     * On Repeat: tracks ordered by raw ACT-R activation. Zero network — the caller
     * resolves display data from [MusicBrain.trackMeta]. Blocked artists are skipped;
     * a track with no meta is kept (it just cannot be attributed).
     */
    fun heavyRotation(
        brain: MusicBrain,
        nowMs: Long,
        limit: Int,
    ): List<String> =
        brain.trackPlays.keys
            .asSequence()
            .filter { trackId ->
                val meta = brain.trackMeta[trackId]
                !MusicBrainSkips.isRested(brain, trackId, nowMs) &&
                    (meta == null || !brain.isArtistBlocked(meta.artistKey))
            }.map { it to MusicBrainRanker.baseLevelActivation(brain, it, nowMs) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
            .toList()

    /**
     * Rediscover: one best track per loved-but-quiet artist — strong affinity,
     * enough counted plays, and nothing played for [MusicBrainParams.REDISCOVER_STALE_MS].
     * Ordered by affinity so the most-missed artist leads. Zero network.
     */
    fun rediscover(
        brain: MusicBrain,
        nowMs: Long,
        limit: Int,
    ): List<String> {
        val staleBefore = nowMs - MusicBrainParams.REDISCOVER_STALE_MS

        // One pass over the track library: the best-remembered track per artist
        // (most ring entries, newest play breaks ties).
        data class Best(
            val trackId: String,
            val plays: Int,
            val newest: Long,
        )
        val bestByArtist = HashMap<String, Best>()
        for ((trackId, meta) in brain.trackMeta) {
            val stamps = brain.trackPlays[trackId] ?: continue
            if (stamps.isEmpty() || MusicBrainSkips.isRested(brain, trackId, nowMs)) continue
            val candidate = Best(trackId, stamps.size, stamps.max())
            val current = bestByArtist[meta.artistKey]
            if (current == null ||
                candidate.plays > current.plays ||
                (candidate.plays == current.plays && candidate.newest > current.newest)
            ) {
                bestByArtist[meta.artistKey] = candidate
            }
        }

        return brain.artistAffinity.entries
            .asSequence()
            .filter { (key, aff) ->
                aff.plays >= MusicBrainParams.REDISCOVER_MIN_PLAYS &&
                    aff.score >= MusicBrainParams.REDISCOVER_MIN_SCORE &&
                    aff.lastPlayed in 1 until staleBefore &&
                    !brain.isArtistBlocked(key) &&
                    !MusicBrainRanker.isInDislikeCooldown(brain, key, nowMs)
            }.sortedByDescending { it.value.score }
            .mapNotNull { (key, _) -> bestByArtist[key]?.trackId }
            .take(limit)
            .toList()
    }

    /**
     * Time-of-day rotation: tracks the user actually plays in the CURRENT time
     * bucket, ranked by in-bucket play count with activation as the tie-break.
     * Bucket-conditional, so it complements (not duplicates) On Repeat. Zero network.
     */
    fun timeOfDayRotation(
        brain: MusicBrain,
        nowMs: Long,
        limit: Int,
    ): List<String> {
        val bucket = MusicTimeBucket.fromTimestamp(nowMs)
        return brain.trackPlays.entries
            .asSequence()
            .filter { (trackId, _) ->
                val meta = brain.trackMeta[trackId]
                !MusicBrainSkips.isRested(brain, trackId, nowMs) &&
                    (
                        meta == null ||
                            (!brain.isArtistBlocked(meta.artistKey) && !MusicBrainRanker.isInDislikeCooldown(brain, meta.artistKey, nowMs))
                    )
            }.map { (trackId, stamps) ->
                Triple(trackId, stamps.count { MusicTimeBucket.fromTimestamp(it) == bucket }, stamps)
            }.filter { it.second >= MusicBrainParams.TIME_BUCKET_MIN_PLAYS }
            .sortedWith(
                compareByDescending<Triple<String, Int, List<Long>>> { it.second }
                    .thenByDescending { MusicBrainRanker.baseLevelActivation(brain, it.first, nowMs) },
            ).take(limit)
            .map { it.first }
            .toList()
    }
}
