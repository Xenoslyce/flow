package io.github.aedev.flow.data.stats.replay

import kotlinx.serialization.Serializable

/** Small additive replay state: additive fields keep older JSON readable. */
@Serializable
data class ReplayState(
    val schemaVersion: Int = SCHEMA_VERSION,
    val lastPeriodKey: String = "",
    val lastBuiltAtMs: Long = 0L,
    val pinnedPeriodKey: String = "",
    val seenCards: Set<String> = emptySet(),
    val dismissedCards: Set<String> = emptySet(),
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}
