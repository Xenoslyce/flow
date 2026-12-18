package io.github.aedev.flow.data.recommendation.music

/**
 * How a listen session ended (ULTRA-039). Fraction and played milliseconds alone cannot
 * distinguish a deliberate skip from a phone call, a destroyed service, or a repeat-one loop
 * left running — the cause travels with the session so learning can tell them apart.
 */
enum class ListenEndCause {
    /** The track played to its natural end. */
    COMPLETED,

    /** The listener (or autoplay into the next item) ended it early, uninterrupted. */
    SKIP,

    /** Playback stopped for a non-musical reason: audio-focus loss, stall, or service death. */
    CENSORED,

    /** Repeat-one looped this track; a loop iteration is not a fresh deliberate return. */
    REPEAT_ONE,

    /** The queue was replaced under the session (new playlist, resume swap). */
    REPLACED,
}

/** Censored and replaced ends teach no skip verdict; what was heard still counts. */
internal fun suppressesSkipVerdict(cause: ListenEndCause): Boolean = cause == ListenEndCause.CENSORED || cause == ListenEndCause.REPLACED

/** A repeat-one iteration counts as already-counted when the same track was counted moments ago. */
internal fun isRepeatOneRecount(
    cause: ListenEndCause,
    lastCountedTrackId: String?,
    trackId: String,
    withinSessionGap: Boolean,
): Boolean = cause == ListenEndCause.REPEAT_ONE && withinSessionGap && lastCountedTrackId != null && lastCountedTrackId == trackId
