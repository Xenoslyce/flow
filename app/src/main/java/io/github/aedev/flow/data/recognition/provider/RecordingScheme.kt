// Adapted from Audile (https://github.com/AudileTeam/Audile), Copyright (C) 2023-2026 Aleksey Saenko, GPL-3.0-or-later.
package io.github.aedev.flow.data.recognition.provider

/** One slice to capture, in seconds, with [endSec] exclusive. */
data class SliceSpec(
    val startSec: Int,
    val endSec: Int,
)

/**
 * The sample lengths a recognition provider wants, and the offline fallback clip.
 *
 * Each step starts at the end of the longest slice of the previous step, so a
 * provider gets progressively longer audio without recording the same preamble twice.
 */
data class RecordingScheme(
    val steps: List<List<Int>>,
    val fallback: Int,
    val encodeSteps: Boolean,
) {
    init {
        require(steps.isNotEmpty()) { "A recording scheme needs at least one step" }
        require(steps.all { it.isNotEmpty() }) { "A step cannot be empty" }
        require(steps.all { it == it.sorted() }) { "Durations in a step must be ascending" }
        require(steps.all { it.last() == it.maxOrNull() }) { "The last duration must be the longest" }
        require(steps.all { step -> step.all { it in 1..MAX_SAMPLE_SECONDS } }) {
            "A sample must be between 1 and $MAX_SAMPLE_SECONDS seconds"
        }
        require(fallback in 0..MAX_FALLBACK_SECONDS) { "Fallback must be between 0 and $MAX_FALLBACK_SECONDS seconds" }
    }

    /** Every slice this scheme will ask for, in capture order. */
    fun slices(): List<SliceSpec> {
        var offset = 0
        val result = ArrayList<SliceSpec>()
        for (step in steps) {
            for (duration in step) {
                result.add(SliceSpec(offset, offset + duration))
            }
            offset += step.last()
        }
        return result
    }

    /** Longest point in the capture, in seconds. */
    fun totalSeconds(): Int = slices().maxOf { it.endSec }

    companion object {
        const val MAX_SAMPLE_SECONDS = 12
        const val MAX_FALLBACK_SECONDS = 10

        fun shazam(): RecordingScheme =
            RecordingScheme(
                steps = listOf(listOf(3, 6), listOf(3, 6, 9)),
                fallback = 10,
                encodeSteps = false,
            )
    }
}
