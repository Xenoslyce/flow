package io.github.aedev.flow.data.recommendation.music.station

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.localmedia.FlowDownloadFiles
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.model.toMusicTrack
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.RelatedMusic
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import io.github.aedev.flow.data.recommendation.music.graph.MusicRelatedGraph
import io.github.aedev.flow.utils.NetworkState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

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
    ) : StationSources {
        /** The device's songs without Flow's own downloads, which the station knows as the YouTube songs they are. */
        override suspend fun localMusic(): List<LocalMediaItem> {
            val files = withTimeoutOrNull(LOCAL_WAIT_MS) { localMedia.library.first().music }.orEmpty()
            val flowFiles = withTimeoutOrNull(LOCAL_WAIT_MS) { downloads.downloadedTracks.first() }.orEmpty()
            return FlowDownloadFiles(flowFiles).viewersOwn(files)
        }

        override suspend fun liked(): List<MusicTrack> = likes.getLikedMusicFlow().first().map { it.toMusicTrack() }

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

        override suspend fun youTubeTwin(seed: StationSeed): String? =
            origins.youTubeId(seed.id)
                ?: graph
                    .youTubeCopy(
                        MusicTrack(videoId = seed.id, title = seed.name, artist = seed.artist, thumbnailUrl = "", duration = 0),
                    )?.videoId

        /** Whether the graph already holds a related list or a channel page for these: disk only, never a fetch. */
        suspend fun hasStoredGraph(
            anchors: List<String>,
            channelIds: List<String>,
        ): Boolean = anchors.any { graph.relatedFor(it) != null } || channelIds.any { graph.artistFor(it) != null }

        private companion object {
            const val SEARCH_LIMIT = 20
            const val LOCAL_WAIT_MS = 5_000L
        }
    }
