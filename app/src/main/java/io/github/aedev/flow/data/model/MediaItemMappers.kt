package io.github.aedev.flow.data.model

import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.VideoHistoryEntry
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.isTopicChannel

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

/** This like with what YouTube reports for the video, keeping any title or picture it already had. */
fun LikedVideoInfo.withDetailsOf(track: MusicTrack): LikedVideoInfo =
    copy(
        title = title.takeUnless { it.isBlank() || it == videoId } ?: track.title,
        thumbnail = thumbnail.ifBlank { track.thumbnailUrl },
        // A channel's "- Topic" name stood in for the artist until YouTube Music named one.
        channelName =
            channelName.takeUnless { it.isBlank() || (isTopicChannel(it) && track.artist.isNotBlank() && !isTopicChannel(track.artist)) }
                ?: track.artist,
        channelId = channelId?.takeIf(String::isNotBlank) ?: track.channelId.takeIf(String::isNotBlank),
        durationSeconds = durationSeconds.takeIf { it > 0 } ?: track.duration,
    )

fun LikedVideoInfo.withDetailsOf(video: Video): LikedVideoInfo =
    copy(
        title = title.takeUnless { it.isBlank() || it == videoId } ?: video.title,
        thumbnail = thumbnail.ifBlank { video.thumbnailUrl },
        channelName = channelName.ifBlank { video.channelName },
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
