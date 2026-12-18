package io.github.aedev.flow.player.radio

import android.util.Log
import io.github.aedev.flow.data.localmedia.FlowDownloadFiles
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.DownloadedTrack
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.recommendation.music.OffYouTubeLikes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Fork: the copy a SoundCloud or Bandcamp radio pick plays. The same song as a file on the device
 * plays first (one of Flow's own downloads as the YouTube song it came from), then the song YouTube
 * Music has, and the upload itself only when neither does: a file needs no network, and YouTube
 * Music's song is the clean audio. The pick keeps the upload as [RadioWhy.original], so the song
 * menu can switch to it. A search that fails or takes too long keeps the upload.
 */
@Singleton
class RadioCopies
    @Inject
    constructor(
        private val localMedia: LocalMediaRepository,
        private val localPreferences: LocalMediaPreferences,
        private val downloads: DownloadManager,
        private val youTubeCopies: OffYouTubeLikes,
    ) {
        @Volatile private var shelved: Shelved? = null

        /** [picks], each SoundCloud or Bandcamp song playing the better copy found in time. */
        suspend fun better(picks: List<RadioPick>): List<RadioPick> {
            if (picks.none(::isUpload)) return picks
            return try {
                val shelf = shelf()
                val searches = Semaphore(PARALLEL_SEARCHES)
                val found =
                    coroutineScope {
                        picks
                            .filter(::isUpload)
                            .map { pick -> async { pick.track.videoId to copyOf(pick.track, shelf, searches) } }
                            .awaitAll()
                    }.mapNotNull { (id, copy) -> copy?.let { id to it } }.toMap()
                picks.map { pick -> found[pick.track.videoId]?.let { (copy, lane) -> pick.playing(copy, lane) } ?: pick }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Radio copies failed: ${e.message}")
                picks
            }
        }

        private suspend fun copyOf(
            track: MusicTrack,
            shelf: SongShelf,
            searches: Semaphore,
        ): Pair<MusicTrack, RadioLane>? {
            shelf.find(track)?.let { return it to RadioLane.FILES }
            // The wait counts the turn for a search too, so a big batch never holds its lane up past it.
            val copy = withTimeoutOrNull(SEARCH_WAIT_MS) { searches.withPermit { youTubeCopy(track) } } ?: return null
            if (!youTubeCopyReplaces(track, copy)) return null
            return copy to if (copy.isVideoSong) RadioLane.YOUTUBE_VIDEO else RadioLane.YOUTUBE_MUSIC
        }

        private suspend fun youTubeCopy(track: MusicTrack): MusicTrack? =
            try {
                youTubeCopies.youTubeCopy(track)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No YouTube copy for a radio pick: ${e.message}")
                null
            }

        /** The device's songs: Flow's downloads first, then the viewer's own files they have not hidden. Kept until either changes. */
        private suspend fun shelf(): SongShelf {
            val settings = localPreferences.settings.first()
            val files = localMedia.library.first().music
            val rows = withTimeoutOrNull(DOWNLOADS_WAIT_MS) { downloads.downloadedTracks.first() }.orEmpty()
            shelved?.takeIf { it.files == files && it.rows == rows && it.settings == settings }?.let { return it.shelf }
            val shown = files.filter { it.hiddenReason(settings) == null }
            val own = FlowDownloadFiles(rows).viewersOwn(shown).map { it.toMusicTrack() }
            return SongShelf(rows.map { it.track } + own).also { shelved = Shelved(files, rows, settings, it) }
        }

        private class Shelved(
            val files: List<LocalMediaItem>,
            val rows: List<DownloadedTrack>,
            val settings: LocalMediaSettings,
            val shelf: SongShelf,
        )

        private companion object {
            const val TAG = "RadioCopies"
            const val PARALLEL_SEARCHES = 4
            const val SEARCH_WAIT_MS = 5_000L
            const val DOWNLOADS_WAIT_MS = 3_000L
        }
    }

/** A SoundCloud or Bandcamp song that plays as found, with no other copy in its place yet. */
private fun isUpload(pick: RadioPick): Boolean = ExternalMusicIds.isExternal(pick.track.videoId) && pick.why.playedFrom == null

/** This pick playing [other], a copy of its song from [lane], the upload kept to switch back to. */
internal fun RadioPick.playing(
    other: MusicTrack,
    lane: RadioLane,
): RadioPick = copy(track = other, why = why.copy(playedFrom = lane, original = why.original ?: track))

/**
 * Whether a YouTube copy may play in [track]'s place: both lengths must be known and close, so a
 * copy of unknown length never displaces the upload it might not match. The shelf keeps the looser
 * rule ([SongShelf.closeInLength]): Flow's own downloads and files are the listener's library.
 */
internal fun youTubeCopyReplaces(
    track: MusicTrack,
    copy: MusicTrack,
): Boolean = track.duration > 0 && copy.duration > 0 && SongShelf.closeInLength(track, copy)

/**
 * Songs by [SongIdentity], to find a song's own copy among many: a title key leads to the copies
 * filed under it, and a copy is the song when their credits share an artist and their lengths are
 * close ([closeInLength]), so a remix, a live take or an extended mix stays its own song. The first
 * copy filed for a song is the one found, so the best copies go first.
 */
internal class SongShelf(
    copies: List<MusicTrack>,
) {
    private val byTitle = HashMap<String, MutableList<Pair<String, MusicTrack>>>()

    init {
        copies.forEach { copy -> readings(copy).forEach { (key, artist) -> byTitle.getOrPut(key) { ArrayList(1) }.add(artist to copy) } }
    }

    /** The copy of [track]'s song, or null when the shelf has none. */
    fun find(track: MusicTrack): MusicTrack? =
        readings(track).firstNotNullOfOrNull { (key, artist) ->
            byTitle[key]?.firstOrNull { (filed, copy) -> SongIdentity.sameArtist(filed, artist) && closeInLength(track, copy) }?.second
        }

    companion object {
        /** Lengths within this many seconds, or a tenth of the longer, are one recording's. */
        private const val LENGTH_SLACK_SECONDS = 15
        private const val LENGTH_SLACK_SHARE = 10

        /** Whether two copies are close enough in length to be one recording; an unknown length is no evidence either way. */
        fun closeInLength(
            a: MusicTrack,
            b: MusicTrack,
        ): Boolean {
            if (a.duration <= 0 || b.duration <= 0) return true
            val slack = maxOf(LENGTH_SLACK_SECONDS, maxOf(a.duration, b.duration) / LENGTH_SLACK_SHARE)
            return abs(a.duration - b.duration) <= slack
        }

        private fun readings(track: MusicTrack): List<Pair<String, String>> =
            SongIdentity.readings(track.title, track.artist).map { (title, artist) -> SongIdentity.titleKey(title, artist) to artist }
    }
}
