package io.github.aedev.flow.data.music.pages

import io.github.aedev.flow.data.localmedia.DeviceMusic
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicPlaylist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.PlaylistDetails
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.BandcampJson
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SoundCloudJson
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The songs an artist page lists before its See all. */
internal const val SOURCE_TOP_SONGS = 5
private const val SET_TRACKS_PER_ASK = 50
private const val ARTIST_ROWS = "50"
private const val UPLOADS_ROWS = "200"

/**
 * The artist page's radio button takes no YouTube mix here: Radio starts from the page's first song,
 * which the player keeps going from that song's own source.
 */
const val SOURCE_RADIO_FROM_SONGS = ""

/** Where a page that is not YouTube Music's comes from, which names its shelves. */
enum class SourcePageOrigin { DEVICE, SOUNDCLOUD, BANDCAMP }

/** What a collection header calls a page when "Album" or "Playlist" would be wrong. */
enum class SourceCollectionLabel { SINGLE, UPLOADS, SONGS }

/** An artist page from the device, SoundCloud or Bandcamp, in the shape YouTube Music's page draws. */
data class SourceArtistPage(
    val details: ArtistDetails,
    val origin: SourcePageOrigin,
    /** The artist's own page on the site, for the link button; empty for the device. */
    val pageUrl: String = "",
    /** The device library's key for a device artist, for the shelves that look them up elsewhere. */
    val deviceKey: String? = null,
    val songCount: Int = 0,
    val followers: Long = 0,
    /** Bandcamp's songs shelf is one release's, and takes that release's title. */
    val songsShelfTitle: String? = null,
)

/** An album or playlist page from the device, SoundCloud or Bandcamp, as YouTube Music's page draws one. */
data class SourceCollectionPage(
    val details: PlaylistDetails,
    val origin: SourcePageOrigin,
    val isAlbum: Boolean,
    /** The release's own page on the site, for Share; empty for the device. */
    val pageUrl: String = "",
    val label: SourceCollectionLabel? = null,
)

/**
 * Fork: the artist, album and playlist pages Flow builds for what YouTube Music does not have. The
 * device's follow the library as it changes, with Flow's own downloads left out ([DeviceMusic]).
 * SoundCloud's and Bandcamp's are read once per open, and come back null when the site cannot be
 * read, so the page offers Retry. Nothing here is stored.
 */
@Singleton
class SourcePageRepository
    @Inject
    constructor(
        private val deviceMusic: DeviceMusic,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
    ) {
        /** The artist page [page] names; null when it has no artist, or the site could not be read. */
        fun artist(page: SourcePage): Flow<SourceArtistPage?> =
            when (page) {
                is SourcePage.DeviceArtist -> device { deviceArtistPage(it, page.key) }
                is SourcePage.BandcampArtist -> once { bandcampArtist(page.bandId) }
                is SourcePage.SoundCloudArtist -> once { soundCloudArtist(page.user) }
                else -> flowOf(null)
            }

        /** The album or playlist page [page] names; null when it has none, or the site could not be read. */
        fun collection(page: SourcePage): Flow<SourceCollectionPage?> =
            when (page) {
                is SourcePage.DeviceAlbum -> device { deviceAlbumPage(it, page.key) }
                is SourcePage.DeviceSongs -> device { deviceSongsPage(it, page.artistKey) }
                is SourcePage.BandcampRelease -> once { bandcampRelease(page) }
                is SourcePage.BandcampSongRelease -> once { bandcampSongRelease(page.songId) }
                is SourcePage.SoundCloudSet -> once { soundCloudSet(page.setId) }
                is SourcePage.SoundCloudUploads -> once { soundCloudUploads(page.userId) }
                else -> flowOf(null)
            }

        /** One read of a collection's songs, for a menu's Play, Shuffle or Radio. */
        suspend fun songsOf(page: SourcePage): List<MusicTrack> =
            collection(page)
                .first()
                ?.details
                ?.tracks
                .orEmpty()

        private fun <T> device(build: (LocalMusicLibrary) -> T?): Flow<T?> =
            deviceMusic.library
                .map(build)
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)

        private fun <T> once(read: suspend () -> T?): Flow<T?> = flow { emit(quietly(read)) }

        private suspend fun bandcampArtist(bandId: Long): SourceArtistPage? {
            val body = bandcamp.api(SourcePagesJson.BAND_DETAILS_URL, SourcePagesJson.bandDetailsRequest(bandId))
            val (info, releases) = SourcePagesJson.bandArtist(body) ?: return null
            val first = releases.firstOrNull()
            val firstSongs = (first?.page as? SourcePage.BandcampRelease)?.let { quietly { readRelease(it) } }
            val (albums, singles) = releases.partition(SourceRelease::isAlbum)
            val details =
                ArtistDetails(
                    name = info.name,
                    channelId = SourcePage.BandcampArtist(bandId).id,
                    thumbnailUrl = info.photoUrl.ifEmpty { first?.artworkUrl.orEmpty() },
                    subscriberCount = 0,
                    description = info.bio,
                    topTracks = firstSongs?.songs.orEmpty().map(SourceSong::toMusicTrack),
                    albums = albums.map { it.playlist() },
                    singles = singles.map { it.playlist() },
                    topTracksBrowseId = first?.page?.id,
                    radioPlaylistId = SOURCE_RADIO_FROM_SONGS,
                )
            return SourceArtistPage(
                details = details,
                origin = SourcePageOrigin.BANDCAMP,
                pageUrl = info.pageUrl,
                songsShelfTitle = firstSongs?.title ?: first?.title,
            )
        }

        private suspend fun soundCloudArtist(user: String): SourceArtistPage? {
            val body =
                if (user.all(Char::isDigit)) {
                    soundCloud.read("users/$user")
                } else {
                    soundCloud.read("resolve", mapOf("url" to user))
                }
            val (id, info) = SourcePagesJson.soundCloudUser(body) ?: return null
            return coroutineScope {
                val uploads = async { quietly { SoundCloudJson.songs(soundCloud.read("users/$id/tracks", rows(ARTIST_ROWS))) }.orEmpty() }
                val albums = async { sets("users/$id/albums") }
                val playlists = async { sets("users/$id/playlists_without_albums") }
                val songs = uploads.await().map(SourceSong::toMusicTrack)
                val details =
                    ArtistDetails(
                        name = info.name,
                        channelId = SourcePage.SoundCloudArtist(id.toString()).id,
                        thumbnailUrl = info.photoUrl,
                        subscriberCount = 0,
                        description = info.bio,
                        topTracks = songs,
                        albums = albums.await().map { it.playlist() },
                        featuredOn = playlists.await().map { it.playlist() },
                        topTracksBrowseId = SourcePage.SoundCloudUploads(id).id.takeIf { songs.size > SOURCE_TOP_SONGS },
                        radioPlaylistId = SOURCE_RADIO_FROM_SONGS,
                    )
                SourceArtistPage(
                    details = details,
                    origin = SourcePageOrigin.SOUNDCLOUD,
                    pageUrl = info.pageUrl,
                    followers = info.followers,
                )
            }
        }

        private suspend fun sets(path: String): List<SourceRelease> =
            quietly { SourcePagesJson.soundCloudSets(soundCloud.read(path, rows(ARTIST_ROWS))) }.orEmpty()

        private suspend fun bandcampRelease(page: SourcePage.BandcampRelease): SourceCollectionPage? =
            readRelease(page)?.let { read ->
                releasePage(page.id, read, SourcePageOrigin.BANDCAMP, SourceCollectionLabel.SINGLE.takeUnless { page.isAlbum })
            }

        /** The album a Bandcamp song is on when its details name one; else the song's own release. */
        private suspend fun bandcampSongRelease(songId: String): SourceCollectionPage? {
            val (bandId, trackId) = ExternalMusicIds.bandcampIds(songId) ?: return null
            val own = SourcePage.BandcampRelease(bandId, trackId, isAlbum = false)
            val body = releaseBody(own) ?: return null
            SourcePagesJson.albumOfTrack(body)?.let { album -> bandcampRelease(album)?.let { return it } }
            val read = SourcePagesJson.bandRelease(body, isAlbum = false) ?: return null
            return releasePage(own.id, read, SourcePageOrigin.BANDCAMP, SourceCollectionLabel.SINGLE)
        }

        private suspend fun readRelease(page: SourcePage.BandcampRelease): SourceReleaseRead? =
            releaseBody(page)?.let { SourcePagesJson.bandRelease(it, page.isAlbum) }

        /** A release's `tralbum_details`: asked as the Bandcamp app asks it, then posted as Camper asks it. */
        private suspend fun releaseBody(page: SourcePage.BandcampRelease): String? {
            val asked =
                quietly { bandcamp.api(SourcePagesJson.releaseUrl(page.bandId, page.itemId, page.isAlbum)) }
                    ?.takeIf { SourcePagesJson.bandRelease(it, page.isAlbum) != null }
            return asked ?: quietly {
                bandcamp.api(BandcampJson.DETAILS_POST_URL, SourcePagesJson.releaseRequest(page.bandId, page.itemId, page.isAlbum))
            }
        }

        private suspend fun soundCloudSet(setId: Long): SourceCollectionPage? {
            val (read, missing) = SourcePagesJson.soundCloudSet(soundCloud.read("playlists/$setId")) ?: return null
            val rest =
                missing.chunked(SET_TRACKS_PER_ASK).flatMap { ids ->
                    quietly {
                        SourcePagesJson.soundCloudTracks(soundCloud.read("tracks", mapOf("ids" to ids.joinToString(","))), ids)
                    }.orEmpty()
                }
            return releasePage(SourcePage.SoundCloudSet(setId).id, read.copy(songs = read.songs + rest), SourcePageOrigin.SOUNDCLOUD, null)
        }

        private suspend fun soundCloudUploads(userId: Long): SourceCollectionPage? {
            val (_, info) = SourcePagesJson.soundCloudUser(soundCloud.read("users/$userId")) ?: return null
            val tracks = SoundCloudJson.songs(soundCloud.read("users/$userId/tracks", rows(UPLOADS_ROWS))).map(SourceSong::toMusicTrack)
            val details =
                PlaylistDetails(
                    id = SourcePage.SoundCloudUploads(userId).id,
                    title = info.name,
                    thumbnailUrl = info.photoUrl,
                    author = info.name,
                    authorId = SourcePage.SoundCloudArtist(userId.toString()).id,
                    trackCount = tracks.size,
                    tracks = tracks,
                )
            return SourceCollectionPage(
                details = details,
                origin = SourcePageOrigin.SOUNDCLOUD,
                isAlbum = false,
                pageUrl =
                    info.pageUrl
                        .takeIf(String::isNotEmpty)
                        ?.let { "$it/tracks" }
                        .orEmpty(),
                label = SourceCollectionLabel.UPLOADS,
            )
        }

        private fun rows(limit: String): Map<String, String> = mapOf("limit" to limit)

        private suspend fun <T> quietly(read: suspend () -> T?): T? =
            try {
                read()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
    }

/**
 * The device artist [key] as an artist page: every song, their own albums newest first and then the
 * rest; albums of several songs, and singles of one. Null once the device has nothing by them.
 */
internal fun deviceArtistPage(
    music: LocalMusicLibrary,
    key: String,
): SourceArtistPage? {
    val artist = music.artist(key) ?: return null
    val albums = music.albumsByArtist(key).sortedWith(compareByDescending<LocalAlbum> { it.year ?: 0 }.thenBy(LocalAlbum::sortKey))
    val albumKeys = albums.mapTo(HashSet(), LocalAlbum::key)
    val songs = (albums.flatMap(LocalAlbum::songs) + artist.songs.filter { it.albumKey !in albumKeys }).map(LocalSong::track)
    val tracks = songs.distinctBy(MusicTrack::videoId)
    val (full, singles) = albums.partition { it.songCount > 1 }
    val details =
        ArtistDetails(
            name = artist.name,
            channelId = SourcePage.DeviceArtist(key).id,
            thumbnailUrl = albums.firstNotNullOfOrNull(LocalAlbum::artworkUri) ?: artist.artworkUri.orEmpty(),
            subscriberCount = 0,
            topTracks = tracks,
            albums = full.map(LocalAlbum::playlist),
            singles = singles.map(LocalAlbum::playlist),
            topTracksBrowseId = SourcePage.DeviceSongs(key).id.takeIf { tracks.size > SOURCE_TOP_SONGS },
            radioPlaylistId = SOURCE_RADIO_FROM_SONGS,
        )
    return SourceArtistPage(details, SourcePageOrigin.DEVICE, deviceKey = key, songCount = tracks.size)
}

/** The device album [key] in track order; its year goes where an album page shows it. */
internal fun deviceAlbumPage(
    music: LocalMusicLibrary,
    key: String,
): SourceCollectionPage? {
    val album = music.album(key) ?: return null
    val tracks = album.songs.map(LocalSong::track)
    val details =
        PlaylistDetails(
            id = SourcePage.DeviceAlbum(key).id,
            title = album.title,
            thumbnailUrl = album.artworkUri.orEmpty(),
            author = album.artist,
            authorId = SourcePage.DeviceArtist(album.artistKey).id,
            trackCount = tracks.size,
            description = album.year?.toString(),
            tracks = tracks,
        )
    return SourceCollectionPage(details, SourcePageOrigin.DEVICE, isAlbum = true)
}

/** Every device song of the artist [artistKey], in the artist page's order: the page's See all. */
internal fun deviceSongsPage(
    music: LocalMusicLibrary,
    artistKey: String,
): SourceCollectionPage? {
    val page = deviceArtistPage(music, artistKey) ?: return null
    val artist = page.details
    val details =
        PlaylistDetails(
            id = SourcePage.DeviceSongs(artistKey).id,
            title = artist.name,
            thumbnailUrl = artist.thumbnailUrl,
            author = artist.name,
            authorId = artist.channelId,
            trackCount = artist.topTracks.size,
            tracks = artist.topTracks,
        )
    return SourceCollectionPage(details, SourcePageOrigin.DEVICE, isAlbum = false, label = SourceCollectionLabel.SONGS)
}

private fun LocalAlbum.playlist(): MusicPlaylist =
    MusicPlaylist(
        id = SourcePage.DeviceAlbum(key).id,
        title = title,
        thumbnailUrl = artworkUri.orEmpty(),
        trackCount = songCount,
        author = year?.toString().orEmpty(),
        authorId = SourcePage.DeviceArtist(artistKey).id,
        authorName = artist,
    )

private fun SourceRelease.playlist(): MusicPlaylist =
    MusicPlaylist(
        id = page.id,
        title = title,
        thumbnailUrl = artworkUrl,
        author = year?.toString().orEmpty(),
        authorName = artist,
    )

private fun releasePage(
    id: String,
    read: SourceReleaseRead,
    origin: SourcePageOrigin,
    label: SourceCollectionLabel?,
): SourceCollectionPage {
    val tracks = read.songs.map(SourceSong::toMusicTrack).distinctBy(MusicTrack::videoId)
    val details =
        PlaylistDetails(
            id = id,
            title = read.title,
            thumbnailUrl = read.artworkUrl,
            author = read.artist,
            authorId = read.artistPage?.id,
            trackCount = tracks.size,
            // An album page shows its year where YouTube's does; a playlist shows its own words.
            description = if (read.isAlbum) read.year?.toString() else read.description.takeIf(String::isNotBlank),
            tracks = tracks,
        )
    return SourceCollectionPage(details, origin, read.isAlbum || label == SourceCollectionLabel.SINGLE, read.pageUrl, label)
}
