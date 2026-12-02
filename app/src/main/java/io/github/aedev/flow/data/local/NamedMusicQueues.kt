package io.github.aedev.flow.data.local

import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Several named queues as one JSON value, so adding a queue needs no Room schema change. A missing or
 * unreadable value decodes to empty state: a damaged record must never stop the player from starting.
 */
@Serializable
data class NamedMusicQueues(
    val version: Int = VERSION,
    val activeId: String = "",
    val queues: List<NamedMusicQueue> = emptyList(),
) {
    /** Newest last; [id] is stable across renames and is what the player keeps as its active key. */
    @Serializable
    data class NamedMusicQueue(
        val id: String,
        val name: String,
        val tracks: List<MusicTrack> = emptyList(),
    )

    val active: NamedMusicQueue? get() = queues.firstOrNull { it.id == activeId }

    val isEmpty: Boolean get() = queues.isEmpty()

    fun queue(id: String): NamedMusicQueue? = queues.firstOrNull { it.id == id }

    fun withQueue(
        queue: NamedMusicQueue,
        activate: Boolean = false,
    ): NamedMusicQueues {
        if (queue.id.isBlank()) return this
        val cleaned = queue.copy(id = queue.id.trim(), name = queue.name.trim(), tracks = cleanTracks(queue.tracks))
        val next = (queues.filterNot { it.id == cleaned.id } + cleaned).takeLast(MAX_QUEUES)
        val nextActive =
            if (activate || activeId.isBlank() || next.none { it.id == activeId }) {
                cleaned.id
            } else {
                activeId
            }
        return copy(queues = next, activeId = nextActive)
    }

    fun withoutQueue(id: String): NamedMusicQueues {
        val next = queues.filterNot { it.id == id }
        if (next.size == queues.size) return this
        val remaining = if (activeId == id) "" else activeId
        return copy(
            queues = next,
            activeId = remaining.takeIf { candidate -> next.any { it.id == candidate } } ?: next.lastOrNull()?.id.orEmpty(),
        )
    }

    fun withActiveId(id: String): NamedMusicQueues = takeIf { id.isNotBlank() && queues.any { it.id == id } }?.copy(activeId = id) ?: this

    fun withTracks(
        id: String,
        tracks: List<MusicTrack>,
    ): NamedMusicQueues {
        val existing = queue(id) ?: return this
        return withQueue(existing.copy(tracks = tracks))
    }

    companion object {
        const val VERSION = 1

        /** Preference key inside the `fork_music_queues` store. */
        const val KEY = "named_music_queues"

        const val MAX_QUEUES = 12
        const val MAX_TRACKS_PER_QUEUE = 1000

        private const val MAX_NAME_LENGTH = 80

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        fun decode(raw: String?): NamedMusicQueues {
            if (raw.isNullOrBlank()) return NamedMusicQueues()
            val decoded = runCatching { json.decodeFromString(serializer(), raw) }.getOrNull() ?: return NamedMusicQueues()
            return normalize(decoded)
        }

        fun encode(value: NamedMusicQueues): String = json.encodeToString(serializer(), normalize(value))

        private fun normalize(value: NamedMusicQueues): NamedMusicQueues {
            val cleaned =
                value.queues
                    .filter { it.id.isNotBlank() }
                    .map { it.copy(id = it.id.trim(), name = it.name.trim().take(MAX_NAME_LENGTH), tracks = cleanTracks(it.tracks)) }
                    .distinctBy { it.id }
                    .takeLast(MAX_QUEUES)
            val active = value.activeId.takeIf { id -> cleaned.any { it.id == id } } ?: cleaned.lastOrNull()?.id.orEmpty()
            return NamedMusicQueues(version = VERSION, activeId = active, queues = cleaned)
        }

        private fun cleanTracks(tracks: List<MusicTrack>): List<MusicTrack> =
            tracks.filter { it.videoId.isNotBlank() }.distinctBy { it.videoId }.take(MAX_TRACKS_PER_QUEUE)
    }
}
