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
    /**
     * Newest last; [id] is stable across renames and is what the player keeps as its active key. Fork (Jan 2): a queue also
     * keeps where it was left, the song [currentId] at [positionMs], so switching back picks it up there; [source] is the
     * "Playing from" name it had, [radio] whether a radio was running on it, and [kept] false for one kept for you when you
     * switched away from it unsaved. [touchedAt] is when you were last on it. [pool] is the radio's up-next songs below the
     * Endless radio switch, which the radio plays on from when you come back. Older saves read these as not set.
     */
    @Serializable
    data class NamedMusicQueue(
        val id: String,
        val name: String,
        val tracks: List<MusicTrack> = emptyList(),
        val currentId: String = "",
        val positionMs: Long = 0,
        val source: String = "",
        val radio: Boolean = false,
        val kept: Boolean = true,
        val touchedAt: Long = 0,
        val pool: List<MusicTrack> = emptyList(),
    ) {
        /** Whether switching back starts a new radio: a Start radio with none of its own songs kept. */
        val restartsRadio: Boolean get() = radio && pool.isEmpty()

        /** The song to pick up at: the one it was left on, else its first. */
        val resumeTrack: MusicTrack? get() = tracks.firstOrNull { it.videoId == currentId } ?: tracks.firstOrNull()

        /** Where in [resumeTrack] to pick up: only the song it was left on has a place. */
        val resumePositionMs: Long get() = positionMs.takeIf { currentId.isNotBlank() && resumeTrack?.videoId == currentId } ?: 0L
    }

    val active: NamedMusicQueue? get() = queues.firstOrNull { it.id == activeId }

    val isEmpty: Boolean get() = queues.isEmpty()

    fun queue(id: String): NamedMusicQueue? = queues.firstOrNull { it.id == id }

    fun withQueue(
        queue: NamedMusicQueue,
        activate: Boolean = false,
    ): NamedMusicQueues {
        if (queue.id.isBlank()) return this
        val cleaned =
            queue.copy(id = queue.id.trim(), name = queue.name.trim(), tracks = cleanTracks(queue.tracks), pool = cleanPool(queue.pool))
        val next = capped(queues.filterNot { it.id == cleaned.id } + cleaned)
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

    /** Fork (Jan 2): [id]'s place as you leave it or move on in it, the tracks it holds now included. */
    fun withPlace(
        id: String,
        tracks: List<MusicTrack>,
        currentId: String,
        positionMs: Long,
        radio: Boolean,
        touchedAt: Long,
        pool: List<MusicTrack>? = null,
    ): NamedMusicQueues {
        val existing = queue(id) ?: return this
        val place =
            existing.copy(
                tracks = tracks,
                currentId = currentId,
                positionMs = positionMs.coerceAtLeast(0L),
                radio = radio,
                touchedAt = touchedAt,
                pool = pool ?: existing.pool,
            )
        return if (place == existing) this else withQueue(place)
    }

    companion object {
        const val VERSION = 1

        /** Preference key inside the `fork_music_queues` store. */
        const val KEY = "named_music_queues"

        const val MAX_QUEUES = 12

        /** Queues kept for you on a switch, not named by you; past this many the oldest goes first. */
        const val MAX_UNNAMED = 4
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
                    .let(::capped)
            val active = value.activeId.takeIf { id -> cleaned.any { it.id == id } } ?: cleaned.lastOrNull()?.id.orEmpty()
            return NamedMusicQueues(version = VERSION, activeId = active, queues = cleaned)
        }

        /** At most [MAX_UNNAMED] kept-for-you queues and [MAX_QUEUES] in all, oldest out first: those you named go last. */
        private fun capped(queues: List<NamedMusicQueue>): List<NamedMusicQueue> {
            val unnamed = queues.filterNot { it.kept }
            val dropped = unnamed.take((unnamed.size - MAX_UNNAMED).coerceAtLeast(0)).mapTo(HashSet()) { it.id }
            val kept = queues.filterNot { it.id in dropped }
            val over = kept.size - MAX_QUEUES
            if (over <= 0) return kept
            val first = (kept.filterNot { it.kept } + kept.filter { it.kept }).take(over).mapTo(HashSet()) { it.id }
            return kept.filterNot { it.id in first }
        }

        /** The radio's songs a queue keeps: the pool never holds more than the radio's own pool does. */
        const val MAX_POOL_TRACKS = 200

        private fun cleanPool(tracks: List<MusicTrack>): List<MusicTrack> = cleanTracks(tracks).take(MAX_POOL_TRACKS)

        private fun cleanTracks(tracks: List<MusicTrack>): List<MusicTrack> =
            tracks.filter { it.videoId.isNotBlank() }.distinctBy { it.videoId }.take(MAX_TRACKS_PER_QUEUE)
    }
}
