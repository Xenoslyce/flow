package io.github.aedev.flow.data.model

import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.VideoHistoryEntry
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.isTopicChannel
import io.github.aedev.flow.data.music.record.isKnownArtist
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.music.record.isPlaceholderName

private const val MILLIS_PER_SECOND = 1000L

fun VideoHistoryEntry.toMusicTrack(): MusicTrack =
    MusicTrack(
        videoId = videoId,
        title = title,
        artist = channelName,
        thumbnailUrl = thumbnailUrl,
        duration = (duration / MILLIS_PER_SECOND).toInt(),
        channelId = channelId,
    )

fun VideoHistoryEntry.toVideo(): Video =
    Video(
        id = videoId,
        title = title,
        channelName = channelName,
        channelId = channelId,
        thumbnailUrl = thumbnailUrl,
        duration = (duration / MILLIS_PER_SECOND).toInt(),
        viewCount = -1L,
        uploadDate = "",
        timestamp = timestamp,
        isShort = isShort,
    )

fun LikedVideoInfo.toMusicTrack(): MusicTrack =
    MusicTrack(
        videoId = videoId,
        title = title.takeUnless { it == videoId }.orEmpty(),
        artist = channelName,
        thumbnailUrl = thumbnail,
        duration = durationSeconds,
        channelId = channelId.orEmpty(),
    )

/**
 * This like filled from what YouTube Music said about it. A lookup's stand-in ("Unknown Title") is
 * not a value: it never replaces anything and is never kept, so a failed lookup leaves the like
 * as missing, and asked again, rather than saved as if it had a name (OMEGA 9.3).
 */
fun LikedVideoInfo.withDetailsOf(track: MusicTrack): LikedVideoInfo =
    copy(
        title = title.takeIf { isKnownTitle(it, videoId) } ?: track.title.takeIf { isKnownTitle(it, videoId) } ?: title,
        thumbnail = thumbnail.ifBlank { track.thumbnailUrl },
        // A channel's "- Topic" name stood in for the artist until YouTube Music named one.
        channelName =
            channelName.takeUnless { it.isBlank() || isPlaceholderName(it) || (isTopicChannel(it) && isKnownArtist(track.artist)) }
                ?: track.artist.takeUnless { it.isBlank() || isPlaceholderName(it) }
                ?: channelName,
        channelId = channelId?.takeIf(String::isNotBlank) ?: track.channelId.takeIf(String::isNotBlank),
        durationSeconds = durationSeconds.takeIf { it > 0 } ?: track.duration,
    )

/** [withDetailsOf] from a watch page, which writes "Unknown Title" when the page has no title. */
fun LikedVideoInfo.withDetailsOf(video: Video): LikedVideoInfo =
    copy(
        title = title.takeIf { isKnownTitle(it, videoId) } ?: video.title.takeIf { isKnownTitle(it, videoId) } ?: title,
        thumbnail = thumbnail.ifBlank { video.thumbnailUrl },
        channelName =
            channelName.takeUnless { it.isBlank() || isPlaceholderName(it) }
                ?: video.channelName.takeUnless { it.isBlank() || isPlaceholderName(it) }
                ?: channelName,
        channelId = channelId ?: video.channelId.takeIf(String::isNotBlank),
        durationSeconds = durationSeconds.takeIf { it > 0 } ?: video.duration,
    )

fun LikedVideoInfo.toVideo(): Video =
    Video(
        id = videoId,
        title = title,
        channelName = channelName,
        channelId = channelId.orEmpty(),
        thumbnailUrl = thumbnail,
        duration = durationSeconds,
        viewCount = -1L,
        uploadDate = "",
        timestamp = likedAt,
        isMusic = isMusic,
    )
