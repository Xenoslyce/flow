package io.github.aedev.flow.data.video.downloader.work

import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.entity.DownloadEntity
import io.github.aedev.flow.data.music.record.DetailValues
import io.github.aedev.flow.data.music.record.isKnownArtist
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.video.downloader.request.StoredArtist
import io.github.aedev.flow.data.video.downloader.tags.DownloadTags
import io.github.aedev.flow.data.video.downloader.tags.displayArtist
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps what was learned about a downloaded song on its download row, the persisted details record,
 * so the Downloads list, offline playback and a tag repair read it with no request. Only a value the
 * row does not know is filled: a title that is only the id, an artist that is an auto-generated
 * "- Topic" channel's name or nothing, a length of zero. A value the row knows is never replaced.
 */
@Singleton
class DownloadDetailsKeeper
    @Inject
    constructor(
        private val downloadDao: DownloadDao,
    ) {
        suspend fun keep(
            videoId: String,
            update: DetailValues,
        ) {
            val row = downloadDao.getDownloadByVideoId(videoId) ?: return
            val kept = row.keeping(update) ?: return
            downloadDao.updateDetails(
                videoId = videoId,
                title = kept.title,
                uploader = kept.uploader,
                artistsJson = kept.artistsJson,
                duration = kept.duration,
            )
        }
    }

/** The artist line the row's own tags give: its credited artists, else its channel. */
internal fun DownloadEntity.shownArtist(): String? =
    DownloadTags(
        kind = kind,
        videoId = videoId,
        title = title,
        artists = StoredArtist.decode(artistsJson).map { it.name },
        channelName = uploader.takeIf { it.isNotBlank() },
    ).displayArtist()

/** The row's own title, artist and length, as the details record. */
internal fun DownloadEntity.detailValues(): DetailValues =
    DetailValues(
        title = title,
        artist = shownArtist(),
        album = album,
        durationSeconds = duration.toInt().takeIf { it > 0 },
    )

/** This row with [update] filled in where the row does not know a value, or null when nothing changes. */
internal fun DownloadEntity.keeping(update: DetailValues): DownloadEntity? {
    val newTitle = update.title?.trim()?.takeIf { !isKnownTitle(title, videoId) && isKnownTitle(it, videoId) }
    val newArtist = update.artist?.trim()?.takeIf { !isKnownArtist(shownArtist()) && isKnownArtist(it) }
    val newDuration = update.durationSeconds?.takeIf { duration <= 0 && it > 0 }
    if (newTitle == null && newArtist == null && newDuration == null) return null
    val credited = StoredArtist.decode(artistsJson).isNotEmpty()
    return copy(
        title = newTitle ?: title,
        uploader = newArtist ?: uploader,
        artistsJson = if (newArtist != null && credited) StoredArtist.encode(listOf(StoredArtist(newArtist))) else artistsJson,
        duration = newDuration?.toLong() ?: duration,
    )
}
