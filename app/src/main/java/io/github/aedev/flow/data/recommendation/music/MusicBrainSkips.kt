/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

/**
 * What a skip actually says. A single penalty cannot express any of these, which
 * is why the brain gets a verdict instead of one more negative number.
 */
enum class MusicSkipVerdict {
    /** A mis-tap or a click-through: nothing was learned. */
    NONE,

    /** An artist never counted before. Says nothing about taste; the lane takes the blame. */
    COLD_SKIP,

    /** A known artist and a song the user has not played yet. Rest the song only. */
    WARM_SKIP,

    /** A song the user has genuinely played before. Rest it; never punish the artist. */
    FATIGUE,

    /** Repeated deliberate rejection of a well-played artist. Ends in the reversible dislike. */
    AVERSION,
}

data class MusicSkipOutcome(
    val verdict: MusicSkipVerdict,
    val confidence: Double,
) {
    val isMiss: Boolean get() = verdict != MusicSkipVerdict.NONE
}

/**
 * Pure skip learning, in the same spirit as [MusicBrainLearn]: no I/O, no Android,
 * every mutation under the engine mutex.
 *
 * The important asymmetry: a skip of an unheard song is evidence about the
 * RECOMMENDER that served it, a skip of a song played fifty times is evidence
 * about the SONG, and only repeated deliberate skips of the same artist are
 * evidence about the ARTIST.
 */
internal object MusicBrainSkips {
    /**
     * How far into the skip window the listener got, 0..1. Skips only exist below
     * the first milestone, so this is the whole ramp: bailing on the first second
     * is weaker evidence than bailing at 14%.
     */
    private fun position(percentPlayed: Double): Double {
        val window = MusicBrainParams.milestones[0]
        return if (window <= 0.0) 1.0 else (percentPlayed / window).coerceIn(0.0, 1.0)
    }

    /**
     * n / (n + k) over counted artist plays, ramped by how far into the skip
     * window the skip happened: a first play carries at most 0.1, a fifty-play
     * artist at most 0.46.
     */
    fun evidence(
        brain: MusicBrain,
        artistKey: String,
        percentPlayed: Double,
    ): Double {
        val plays = brain.artistAffinity[artistKey]?.plays ?: 0
        val base = plays / (plays + MusicBrainParams.SKIP_EVIDENCE_K)
        return (base * (0.5 + 0.5 * position(percentPlayed))).coerceIn(0.0, 1.0)
    }

    /**
     * How much a skip counts against the LANE that served it. Position only: the
     * cold skip is exactly the case where artist evidence is zero, and it is still
     * the clearest signal a recommender ever gets.
     */
    fun laneWeight(percentPlayed: Double): Double = 0.25 + 0.25 * position(percentPlayed)

    /**
     * A skip is only evidence about the ARTIST once there is a real listening
     * history to contradict. Three skips cannot cool down an artist the user has
     * barely played, so those skips never even become strikes.
     */
    private fun canCoolDown(
        brain: MusicBrain,
        artistKey: String,
    ): Boolean = (brain.artistAffinity[artistKey]?.plays ?: 0) >= MusicBrainParams.AVERSION_MIN_PLAYS

    fun classify(
        brain: MusicBrain,
        trackId: String,
        artistKey: String,
        percentPlayed: Double,
        nowMs: Long,
    ): MusicSkipOutcome {
        if (percentPlayed >= MusicBrainParams.milestones[0]) {
            return MusicSkipOutcome(MusicSkipVerdict.NONE, 0.0)
        }
        if (artistKey.isEmpty()) return MusicSkipOutcome(MusicSkipVerdict.NONE, 0.0)

        val confidence = evidence(brain, artistKey, percentPlayed)
        val trackPlays = brain.trackPlays[trackId]?.size ?: 0
        val affinity = brain.artistAffinity[artistKey]
        val known = (affinity?.plays ?: 0) > 0 || (affinity?.score ?: 0.0) >= MusicBrainParams.REDISCOVER_MIN_SCORE

        // Track fatigue is checked first: an artist the user loves must never be
        // punished because one of their songs got old.
        if (trackPlays >= MusicBrainParams.FATIGUE_MIN_PLAYS) {
            return MusicSkipOutcome(MusicSkipVerdict.FATIGUE, confidence)
        }
        val recentSkips =
            brain.artistSkipEvents[artistKey]
                .orEmpty()
                .count { nowMs - it <= MusicBrainParams.AVERSION_WINDOW_MS }
        if (canCoolDown(brain, artistKey) && recentSkips >= MusicBrainParams.AVERSION_SKIPS - 1) {
            return MusicSkipOutcome(MusicSkipVerdict.AVERSION, confidence)
        }
        if (known) return MusicSkipOutcome(MusicSkipVerdict.WARM_SKIP, confidence)
        return MusicSkipOutcome(MusicSkipVerdict.COLD_SKIP, confidence)
    }

    /**
     * Classify and learn from one deliberate skip. [lane] is the ranking surface
     * that served the track, when known; it is the only thing blamed for a cold skip.
     */
    fun apply(
        brain: MusicBrain,
        trackId: String,
        artistKey: String,
        percentPlayed: Double,
        lane: String?,
        nowMs: Long,
    ): MusicSkipOutcome {
        // Lane misses and rests age on the same lazy daily clock as the rotation
        // overlay, so a session of pure skipping still gets its decay.
        MusicBrainLearn.decayRotationIfDue(brain, nowMs)
        val outcome = classify(brain, trackId, artistKey, percentPlayed, nowMs)
        if (!outcome.isMiss) return outcome
        val confidence = outcome.confidence.coerceIn(0.05, 1.0)

        when (outcome.verdict) {
            MusicSkipVerdict.COLD_SKIP -> {
                Unit
            }

            MusicSkipVerdict.WARM_SKIP -> {
                restTrack(brain, trackId, nowMs + MusicBrainParams.SKIP_REST_SHORT_MS)
                nudgeAppetiteDown(brain, confidence)
            }

            MusicSkipVerdict.FATIGUE -> {
                restTrack(brain, trackId, nowMs + MusicBrainParams.SKIP_REST_LONG_MS)
            }

            MusicSkipVerdict.AVERSION -> {
                // Implicit skips never escalate the cooldown into a permanent block;
                // only a second explicit dislike may do that.
                if (artistKey !in brain.dislikedArtists) MusicBrainLearn.applyDislike(brain, artistKey, nowMs)
            }

            MusicSkipVerdict.NONE -> {
                return outcome
            }
        }

        if (outcome.verdict == MusicSkipVerdict.WARM_SKIP && canCoolDown(brain, artistKey)) {
            recordArtistSkip(brain, artistKey, nowMs)
        }
        val servingLane = lane?.trim()?.takeIf { it.isNotEmpty() }
        if (servingLane == MusicBrainRanker.SURFACE_RADIO) {
            brain.radioSkipStreak = (brain.radioSkipStreak + 1).coerceAtMost(MusicBrainParams.RADIO_SKIP_STREAK_CAP)
            brain.lastSkippedArtistKey = artistKey
        }
        servingLane?.let { recordLaneMiss(brain, it, laneWeight(percentPlayed)) }
        MusicBrainLearn.prune(brain)
        return outcome
    }

    /** Explicit feedback bans the exact song for a month; the artist cooldown is separate. */
    fun restOnNotInterested(
        brain: MusicBrain,
        trackId: String,
        nowMs: Long,
    ) {
        restTrack(brain, trackId, nowMs + MusicBrainParams.NOT_INTERESTED_REST_MS)
    }

    /**
     * Fork (Milestone 2): the player's thumbs-down. The song rests until the thumbs-down is taken back, wherever Flow ranks
     * songs, and its artist takes one skip's strike toward the usual cooldown, so one song never sinks a loved artist alone.
     * Taking it back lifts the rest; the strike ages out on its own.
     */
    fun dislikeSong(
        brain: MusicBrain,
        trackIds: List<String>,
        artistKey: String,
        nowMs: Long,
        on: Boolean,
    ) {
        for (id in trackIds) {
            if (id.isEmpty()) continue
            if (on) brain.restedTracks[id] = DISLIKED_UNTIL else brain.restedTracks.remove(id)
        }
        if (on && artistKey.isNotEmpty() && canCoolDown(brain, artistKey)) recordArtistSkip(brain, artistKey, nowMs)
    }

    /** A thumbs-down's rest: never ends by itself, and outlasts every other rest when the list is trimmed. */
    private const val DISLIKED_UNTIL = Long.MAX_VALUE

    private fun restTrack(
        brain: MusicBrain,
        trackId: String,
        untilMs: Long,
    ) {
        if (trackId.isEmpty()) return
        brain.restedTracks[trackId] = maxOf(brain.restedTracks[trackId] ?: 0L, untilMs)
    }

    private fun nudgeAppetiteDown(
        brain: MusicBrain,
        confidence: Double,
    ) {
        brain.discoveryAppetite =
            (brain.discoveryAppetite - MusicBrainParams.APPETITE_REGRESS * confidence)
                .coerceIn(MusicBrainParams.APPETITE_MIN, MusicBrainParams.APPETITE_MAX)
    }

    private fun recordArtistSkip(
        brain: MusicBrain,
        artistKey: String,
        nowMs: Long,
    ) {
        if (artistKey.isEmpty()) return
        val ring = brain.artistSkipEvents.getOrPut(artistKey) { ArrayList(MusicBrainParams.ARTIST_SKIP_RING) }
        ring.add(nowMs)
        while (ring.size > MusicBrainParams.ARTIST_SKIP_RING) ring.removeAt(0)
    }

    private fun recordLaneMiss(
        brain: MusicBrain,
        lane: String,
        confidence: Double,
    ) {
        val next = (brain.laneMiss[lane] ?: 0.0) + confidence
        brain.laneMiss[lane] = next.coerceAtMost(MusicBrainParams.LANE_MISS_CAP)
    }

    fun isRested(
        brain: MusicBrain,
        trackId: String,
        nowMs: Long,
    ): Boolean = (brain.restedTracks[trackId] ?: 0L) > nowMs
}
