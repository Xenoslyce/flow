package io.github.aedev.flow.data.recommendation.music.station

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.localmedia.FlowDownloadFiles
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.model.toMusicTrack
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.RelatedMusic
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import io.github.aedev.flow.data.recommendation.music.graph.MusicRelatedGraph
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongView
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.utils.NetworkState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * The station's reads, each from where the app already keeps it. Network reads go through the
 * graph store first and write back to it, so a station seeded twice reads the same nodes from disk.
 */
@Singleton
class AppStationSources
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val localMedia: LocalMediaRepository,
        private val likes: LikedVideosRepository,
        private val playlists: PlaylistRepository,
        private val graph: MusicGraphStore,
        private val relatedGraph: MusicRelatedGraph,
        private val origins: LocalSongOrigins,
        private val downloads: DownloadManager,
        private val localPreferences: LocalMediaPreferences,
        private val nextSongs: NextSongMemory? = null,
        private val moods: MoodMemory? = null,
    ) : StationSources {
        /**
         * The device's songs the library shows, without Flow's own downloads, which the station knows
         * as the YouTube songs they are. Hidden folders, voice notes and clips under the length limit
         * stay out, as they do in the library and the radio's file lane (ULTRA-022).
         */
        override suspend fun localMusic(): List<LocalMediaItem> {
            val settings = localPreferences.settings.first()
            val files =
                withTimeoutOrNull(LOCAL_WAIT_MS) { localMedia.library.first().music }
                    .orEmpty()
                    .filter { it.hiddenReason(settings) == null }
            val flowFiles = withTimeoutOrNull(LOCAL_WAIT_MS) { downloads.downloadedTracks.first() }.orEmpty()
            return FlowDownloadFiles(flowFiles).viewersOwn(files)
        }

        override suspend fun liked(): List<MusicTrack> = likes.getLikedMusicFlow().first().map { it.toMusicTrack() }

        override suspend fun nextSongOdds(seed: MusicTrack?): ((MusicTrack) -> Double)? {
            val view = nextSongs?.view(seed?.songKey().orEmpty(), System.currentTimeMillis()) ?: return null
            return if (view === NextSongView.NONE) null else { track -> view.score(track.songKey()) }
        }

        override suspend fun historyPicks(
            seed: MusicTrack?,
            known: Set<String>,
            limit: Int,
        ): List<MusicTrack> {
            val seedKey = seed?.songKey().orEmpty()
            val view = nextSongs?.view(seedKey, System.currentTimeMillis()) ?: return emptyList()
            val skip = (known + seedKey).filter { it.isNotEmpty() }.mapTo(HashSet(), HistoryKeys::hash)
            return historyCopies.playable(view.top(limit * HISTORY_SLACK) { it in skip }, limit, online())
        }

        private val historyCopies = StationHistoryCopies(::search)

        override suspend fun soundAlike(seed: MusicTrack?): ((MusicTrack) -> Double)? {
            val heard = moods ?: return null
            if (seed == null || !heard.heard(seed)) return null
            return { track -> heard.alike(seed, track) }
        }

        override suspend fun history(): List<MusicTrack> = playlists.history.first()

        override suspend fun related(videoId: String): RelatedMusic? = relatedGraph.related(videoId)

        override suspend fun artist(channelId: String): ArtistDetails? =
            graph.artistFor(channelId)
                ?: if (online()) InnertubeMusicService.fetchArtistDetails(channelId)?.also { graph.recordArtist(it) } else null

        override suspend fun albumTracks(albumId: String): List<MusicTrack> =
            graph.albumTracks(albumId).ifEmpty {
                if (!online()) return emptyList()
                InnertubeMusicService
                    .fetchAlbum(albumId)
                    ?.also { graph.recordAlbum(it) }
                    ?.tracks
                    .orEmpty()
            }

        override suspend fun search(query: String): List<MusicTrack> =
            if (online() && query.isNotBlank()) YouTubeMusicService.searchMusic(query, SEARCH_LIMIT) else emptyList()

        override fun online(): Boolean = NetworkState.isOnline(context)

        /**
         * The YouTube song a seed is a copy of, as its related-graph anchor.
         *
         * A device file's tags name the song it was downloaded from, but a mis-tagged file must
         * not anchor a station on some other song's graph (ULTRA-036 T10): neither the tagged
         * song nor the graph copy is used until it passes [seedTwinMatches] against the seed's
         * own title, credit and length — the length the seed carries, else its file's, so a
         * seed with no file (a web song) validates from the length it was built with. When
         * neither passes, the station stays local-only.
         */
        override suspend fun youTubeTwin(seed: StationSeed): String? {
            val file = seedFileTrack(seed)
            val title = file?.title ?: seed.name
            val artist = file?.artist ?: seed.artist
            val seedDuration = seedDurationSeconds(seed, file?.duration ?: 0)
            val tagged = origins.youTubeId(seed.id)?.let { twinTrack(it) }
            val copy =
                graph.youTubeCopy(
                    MusicTrack(videoId = seed.id, title = title, artist = artist, thumbnailUrl = "", duration = seedDuration),
                )
            return validatedStationTwin(
                seedTitle = title,
                seedArtist = artist,
                seedDurationSeconds = seedDuration,
                tagged = tagged,
                graphCopy = copy,
            )
        }

        /** The seed file as the library describes it, tags read; null for a seed that is not a file. */
        private suspend fun seedFileTrack(seed: StationSeed): MusicTrack? {
            val mediaStoreId = LocalMediaIds.mediaStoreId(seed.id) ?: return null
            val files = withTimeoutOrNull(LOCAL_WAIT_MS) { localMedia.library.first().music }.orEmpty()
            return files.firstOrNull { it.id == mediaStoreId }?.toMusicTrack()
        }

        /**
         * The tagged song as the graph knows it: the stored seed when its related graph was
         * crawled, else the shared related read — the same read the station makes next for the
         * anchor, stored first and fetched at most once per song (see [MusicRelatedGraph]).
         */
        private suspend fun twinTrack(videoId: String): MusicTrack? = graph.relatedFor(videoId)?.seed ?: relatedGraph.related(videoId)?.seed

        /** Whether the graph already holds a related list or a channel page for these: disk only, never a fetch. */
        suspend fun hasStoredGraph(
            anchors: List<String>,
            channelIds: List<String>,
        ): Boolean = anchors.any { graph.relatedFor(it) != null } || channelIds.any { graph.artistFor(it) != null }

        private companion object {
            const val SEARCH_LIMIT = 20

            /** Picks read per history slot, so songs that can't be found still leave the slots full. */
            const val HISTORY_SLACK = 3
            const val LOCAL_WAIT_MS = 5_000L
        }
    }

/** Lengths within this many seconds, or a tenth of the longer, are one recording's, slack as radio copies use. */
private const val TWIN_LENGTH_SLACK_SECONDS = 15
private const val TWIN_LENGTH_SLACK_SHARE = 10

/**
 * The length a seed's twin is checked against: the length the seed carries, else its file's —
 * a seed kept from before seeds carried lengths still validates from its file. 0 stays unknown
 * and validates nothing (see [seedTwinMatches]).
 */
internal fun seedDurationSeconds(
    seed: StationSeed,
    fileDurationSeconds: Int,
): Int = seed.duration.takeIf { it > 0 } ?: fileDurationSeconds

/**
 * Whether [candidate] is the seed song itself: the same song by title and credit ([SongIdentity.sameSong])
 * and close in length, within the radio copies' slack. An unknown length on either side never
 * validates — same strings at a different length are a live take, a remix or a wrong tag.
 */
internal fun seedTwinMatches(
    seedTitle: String,
    seedArtist: String,
    seedDurationSeconds: Int,
    candidate: MusicTrack?,
): Boolean {
    if (candidate == null) return false
    if (!SongIdentity.sameSong(seedTitle, seedArtist, candidate.title, candidate.artist)) return false
    if (seedDurationSeconds <= 0 || candidate.duration <= 0) return false
    val slack = maxOf(TWIN_LENGTH_SLACK_SECONDS, maxOf(seedDurationSeconds, candidate.duration) / TWIN_LENGTH_SLACK_SHARE)
    return abs(seedDurationSeconds - candidate.duration) <= slack
}

/**
 * The anchor a station may follow from a seed (ULTRA-036 T10): the tagged twin when it passes
 * [seedTwinMatches], else the graph copy when it passes the same check, else null so the station
 * proceeds from the device's own songs alone.
 */
internal fun validatedStationTwin(
    seedTitle: String,
    seedArtist: String,
    seedDurationSeconds: Int,
    tagged: MusicTrack?,
    graphCopy: MusicTrack?,
): String? {
    if (seedTwinMatches(seedTitle, seedArtist, seedDurationSeconds, tagged)) return tagged?.videoId
    if (seedTwinMatches(seedTitle, seedArtist, seedDurationSeconds, graphCopy)) return graphCopy?.videoId
    return null
}
