package io.github.aedev.flow.service

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.record.TrackConfidence
import io.github.aedev.flow.data.music.record.TrackRecord
import io.github.aedev.flow.data.music.record.TrackRecordState
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.music.record.factsWith
import io.github.aedev.flow.player.isVideoListItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val MILLIS_PER_SECOND = 1000L

/**
 * The session's song as its record knows it, so the notification, lock screen and car show the
 * title and artist the app shows. While the playing song's record lacks something it is asked for,
 * as a row on screen would ask, so a song started from the background still fills in. A channel's
 * "- Topic" name never reaches the artist key: until the artist is known the key is left empty.
 */
internal class SessionTrackRecord(
    private val player: Player,
    private val onChange: () -> Unit,
) : Player.Listener {
    private var asked: String? = null

    /** Follows the playing song's record for as long as [scope] lives. */
    fun follow(scope: CoroutineScope) {
        player.addListener(this)
        ask()
        scope.launch {
            try {
                TrackRecords.all
                    .map { records -> player.currentMediaItem?.mediaId?.let(records::get) }
                    .distinctUntilChanged()
                    .collect {
                        ask()
                        onChange()
                    }
            } finally {
                player.removeListener(this@SessionTrackRecord)
                asked?.let(TrackRecords::release)
                asked = null
            }
        }
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) = ask()

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = ask()

    /** [metadata] of [item] with its record's title and artist, or [metadata] itself when they agree. */
    fun overlay(
        item: MediaItem?,
        metadata: MediaMetadata,
    ): MediaMetadata {
        val id = item?.mediaId?.takeIf { it.isNotBlank() } ?: return metadata
        if (item.isVideoListItem) return metadata
        val title = metadata.title?.toString()
        val artist = metadata.artist?.toString()
        val known =
            (TrackRecords.current(id) ?: TrackRecord(id)).merge(
                TrackRecord.of(id, title, artist, durationSeconds = null, confidence = TrackConfidence.LISTED, atMs = 0L),
            )
        val shownTitle = known.title?.value ?: title
        val shownArtist = known.showableArtist
        if (shownTitle == title && shownArtist == artist) return metadata
        return metadata
            .buildUpon()
            .setTitle(shownTitle)
            .setArtist(shownArtist)
            .build()
    }

    /** Asks for the playing song while its record lacks something, and stops asking for the one before. */
    private fun ask() {
        val item = player.currentMediaItem
        val wanted =
            item
                ?.takeUnless { it.mediaId.isBlank() || it.isVideoListItem }
                ?.let(::trackOf)
                ?.takeIf { track ->
                    val facts = track.factsWith(TrackRecords.current(track.videoId))
                    facts.state != TrackRecordState.COMPLETE && !facts.settled
                }
        if (wanted?.videoId == asked) return
        asked?.let(TrackRecords::release)
        asked = wanted?.videoId
        wanted?.let(TrackRecords::request)
    }

    private fun trackOf(item: MediaItem): MusicTrack {
        val metadata = item.mediaMetadata
        return MusicTrack(
            videoId = item.mediaId,
            title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString().orEmpty(),
            thumbnailUrl = "",
            duration = ((metadata.durationMs ?: 0L) / MILLIS_PER_SECOND).toInt(),
        )
    }
}
