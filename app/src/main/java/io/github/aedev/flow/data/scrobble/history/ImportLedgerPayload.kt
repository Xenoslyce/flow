package io.github.aedev.flow.data.scrobble.history

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One replayed play of an import operation (ULTRA-044 generation writer). */
@Serializable
internal data class ImportPlayPayload(
    val artistKey: String,
    val artistDisplay: String,
    val atMs: Long,
    val percent: Double,
    val trackId: String = "",
    val title: String = "",
    val thumbnail: String = "",
)

@Serializable
internal data class ImportTrackPayload(
    val trackId: String,
    val title: String,
    val artistKey: String,
    val artistDisplay: String,
    val thumbnail: String,
    val stamps: List<Long>,
    val historyPlays: Int = 0,
    val historyFirstPlayedMs: Long = 0L,
    val historyLastPlayedMs: Long = 0L,
    val historyBurstPlays: Int = 0,
    val historyBurstStartMs: Long = 0L,
)

/**
 * One ordered mutation the import applied to its detached brain: an explicit like, an alias
 * rekey or a track add. Keeping order preserves alias folding of later track metadata exactly.
 */
@Serializable
internal data class ImportStepPayload(
    val kind: String,
    val artistKey: String? = null,
    val display: String? = null,
    val from: String? = null,
    val to: String? = null,
    val tracks: List<ImportTrackPayload> = emptyList(),
) {
    companion object {
        const val KIND_LIKE = "like"
        const val KIND_REKEY = "rekey"
        const val KIND_TRACKS = "tracks"
    }
}

/**
 * Versioned replay payload for one committed import operation: the plays fed to
 * `MusicBrainImport.replay`, the ordered detached-brain steps (likes, rekeys, tracks) and both
 * clocks (detached replay time and merge time) so a rebuild runs the same import reducer as live
 * learning without fresh network resolution.
 */
@Serializable
internal data class ImportOperationPayload(
    val version: Int = CURRENT_VERSION,
    val replayNowMs: Long,
    val mergeNowMs: Long,
    val listens: List<ImportPlayPayload>,
    val steps: List<ImportStepPayload> = emptyList(),
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val CURRENT_VERSION = 1

        private val json =
            Json {
                encodeDefaults = true
                ignoreUnknownKeys = true
            }

        /** Null when the payload is unreadable or its reducer version is not supported. */
        fun decode(text: String): ImportOperationPayload? =
            runCatching { json.decodeFromString(serializer(), text) }
                .getOrNull()
                ?.takeIf { it.version == CURRENT_VERSION }
    }
}
