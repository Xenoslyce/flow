package io.github.aedev.flow.data.music.record

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.isTopicChannel

/** How much of a song's title, artist and length is known: the three facts every surface shows. */
enum class TrackRecordState {
    /** Neither a title nor an artist: only the id, and the artwork it points to. */
    UNKNOWN,

    /** A title or an artist, but not all three facts. */
    PARTIAL,

    /** Title, artist and length. */
    COMPLETE,
}

/**
 * Where a value came from, weakest first. A channel's name stands in for an artist only until
 * something says who the artist is, and a value never gives way to a weaker one.
 */
enum class TrackConfidence {
    /** A channel's name standing in for an artist, such as an auto-generated "Artist - Topic" channel. */
    CHANNEL,

    /** What a list, a like, a queue or a watch page carried for the song. */
    LISTED,

    /** YouTube Music's own record of the song. */
    AUTHORITATIVE,
}

/** One fact about a song, with how sure it is and when it was learned. */
data class TrackValue<T : Any>(
    val value: T,
    val confidence: TrackConfidence,
    val atMs: Long,
) {
    /**
     * Whether this value takes the place of [existing]: only when it is surer, or when both are
     * authoritative and this one is newer. A late answer from a weaker source never undoes a
     * stronger one, whichever arrived first.
     */
    fun replaces(existing: TrackValue<T>?): Boolean =
        when {
            existing == null -> {
                true
            }

            confidence > existing.confidence -> {
                true
            }

            confidence == TrackConfidence.AUTHORITATIVE && existing.confidence == TrackConfidence.AUTHORITATIVE -> {
                atMs > existing.atMs && value != existing.value
            }

            else -> {
                false
            }
        }
}

/**
 * What the app knows about one song id, merged from every source that has said something about it.
 * [settled] marks a record nothing more will be fetched for (a file on the device, or every retry
 * spent), so a missing fact shows as absent rather than as still loading.
 */
data class TrackRecord(
    val videoId: String,
    val title: TrackValue<String>? = null,
    val artist: TrackValue<String>? = null,
    val durationSeconds: TrackValue<Int>? = null,
    val settled: Boolean = false,
) {
    /** The artist a surface may show: never a channel's name standing in for one. */
    val showableArtist: String?
        get() = artist?.takeIf { it.confidence > TrackConfidence.CHANNEL && !isTopicChannel(it.value) }?.value

    val state: TrackRecordState
        get() = trackRecordState(videoId, title?.value, showableArtist, durationSeconds?.value)

    /** This record with each of [update]'s values that [TrackValue.replaces] the one held; this same instance when none does. */
    fun merge(update: TrackRecord): TrackRecord {
        require(update.videoId == videoId) { "A record merges only with one for the same id" }
        val mergedTitle = pick(title, update.title)
        val mergedArtist = pick(artist, update.artist)
        val mergedDuration = pick(durationSeconds, update.durationSeconds)
        val mergedSettled = settled || update.settled
        val unchanged =
            mergedTitle === title && mergedArtist === artist && mergedDuration === durationSeconds && mergedSettled == settled
        return if (unchanged) this else TrackRecord(videoId, mergedTitle, mergedArtist, mergedDuration, mergedSettled)
    }

    companion object {
        /**
         * A record of what one source says, with absent values left out: a blank title, one that is
         * only the id or a lookup's stand-in, a blank or stand-in artist, a length of zero. An
         * auto-generated "- Topic" channel's name is never more than a channel's name, whatever
         * source carried it.
         */
        fun of(
            videoId: String,
            title: String?,
            artist: String?,
            durationSeconds: Int?,
            confidence: TrackConfidence,
            atMs: Long,
        ): TrackRecord =
            TrackRecord(
                videoId = videoId,
                title = title?.takeIf { isKnownTitle(it, videoId) }?.let { TrackValue(it, confidence, atMs) },
                artist =
                    artist?.takeIf { it.isNotBlank() && !isPlaceholderName(it) }?.let {
                        TrackValue(it, if (isTopicChannel(it)) TrackConfidence.CHANNEL else confidence, atMs)
                    },
                durationSeconds = durationSeconds?.takeIf { it > 0 }?.let { TrackValue(it, confidence, atMs) },
            )
    }
}

/**
 * The stand-in a lookup that found nothing writes where a title belongs. It is never a song's
 * name, so it never counts as one and is never kept as one (OMEGA 9.3).
 */
const val PLACEHOLDER_TITLE = "Unknown Title"

/** The stand-ins a lookup that found nothing writes where an artist or a channel belongs. */
const val PLACEHOLDER_ARTIST = "Unknown Artist"
const val PLACEHOLDER_CHANNEL = "Unknown Channel"

/** A title that says something: not null, not blank, not only the song's id, and not [PLACEHOLDER_TITLE]. */
fun isKnownTitle(
    title: String?,
    videoId: String,
): Boolean = !title.isNullOrBlank() && title.trim().let { it != videoId && !it.equals(PLACEHOLDER_TITLE, ignoreCase = true) }

/**
 * An artist that names who made the song: not blank, not an auto-generated "- Topic" channel's
 * name, and not a lookup's stand-in.
 */
fun isKnownArtist(artist: String?): Boolean = !artist.isNullOrBlank() && !isTopicChannel(artist) && !isPlaceholderName(artist)

/** Whether [name] is one of the stand-ins a lookup writes where it found no name. */
fun isPlaceholderName(name: String): Boolean =
    name.trim().let {
        it.equals(PLACEHOLDER_TITLE, ignoreCase = true) ||
            it.equals(PLACEHOLDER_ARTIST, ignoreCase = true) ||
            it.equals(PLACEHOLDER_CHANNEL, ignoreCase = true)
    }

/**
 * The record state of a song from its title, artist and length. Null and blank count as absent,
 * a title that is only the id counts as absent, and so does an artist that is an auto-generated
 * "- Topic" channel's name: that is the channel, not who the artist is.
 */
fun trackRecordState(
    videoId: String,
    title: String?,
    artist: String?,
    durationSeconds: Int?,
): TrackRecordState {
    val hasTitle = isKnownTitle(title, videoId)
    val hasArtist = isKnownArtist(artist)
    val hasDuration = durationSeconds != null && durationSeconds > 0
    return when {
        hasTitle && hasArtist && hasDuration -> TrackRecordState.COMPLETE
        hasTitle || hasArtist -> TrackRecordState.PARTIAL
        else -> TrackRecordState.UNKNOWN
    }
}

/** What a list, a like or a queue carried for this song, as a record at [atMs]. */
fun MusicTrack.toTrackRecord(
    confidence: TrackConfidence = TrackConfidence.LISTED,
    atMs: Long = 0L,
): TrackRecord = TrackRecord.of(videoId, title, artist, duration, confidence, atMs)

/** What every surface shows for a song: each fact null until something knows it. */
data class TrackFacts(
    val title: String?,
    val artist: String?,
    val durationSeconds: Int?,
    val state: TrackRecordState,
    val settled: Boolean,
)

/**
 * This song as its record knows it, with the song's own values filling only what the record
 * lacks or holds less surely. The song's values count as listed, and stamped at the epoch, so any
 * authoritative answer outranks them. A record for another id says nothing about this song: a
 * surface can hold the last song's record for a frame after its song changes.
 */
fun MusicTrack.factsWith(record: TrackRecord?): TrackFacts {
    val own = record?.takeIf { it.videoId == videoId } ?: TrackRecord(videoId)
    val merged = own.merge(toTrackRecord())
    return TrackFacts(
        title = merged.title?.value,
        artist = merged.showableArtist,
        durationSeconds = merged.durationSeconds?.value,
        state = merged.state,
        settled = merged.settled,
    )
}

private fun <T : Any> pick(
    existing: TrackValue<T>?,
    incoming: TrackValue<T>?,
): TrackValue<T>? {
    if (incoming == null || !incoming.replaces(existing)) return existing
    // The same value from a surer source keeps the surer confidence without a second emission for an equal one.
    return if (existing != null && existing.value == incoming.value && existing.confidence == incoming.confidence) existing else incoming
}
