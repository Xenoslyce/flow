package io.github.aedev.flow.ui.screens.music

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.DeviceMusic
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.localArtistKey
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import io.github.aedev.flow.data.recommendation.music.FavouriteArtist
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

private const val SHARING_TIMEOUT_MS = 5_000L
private const val WEB_SEARCH_ROWS = 40
private const val WEB_SHELF = 20
private const val BANDCAMP_DETAILED = 8

/**
 * Which artist the page asked about, and under which device key, when the page already knows it.
 * [youTubeChannelId] and [bandcampBandId] are the page's own account ids, when it has them: a
 * YouTube Music artist page knows its channel, a Bandcamp page its band; a device page has neither.
 */
private data class ArtistAsk(
    val name: String = "",
    val deviceKey: String? = null,
    val youTubeChannelId: String? = null,
    val bandcampBandId: Long? = null,
)

/** One artist as the device library knows them: the albums filed under them, then everything else that credits them. */
@Immutable
data class DeviceArtist(
    val key: String? = null,
    val albums: List<LocalAlbum> = emptyList(),
    /** Their songs outside those albums: features on someone else's album, and loose tracks. */
    val songs: List<MusicTrack> = emptyList(),
) {
    val isEmpty: Boolean get() = albums.isEmpty() && songs.isEmpty()
}

/**
 * The web shelves and the web reads of [ArtistSources] before they are shown: on an id-backed page
 * the same-name lists hold the name-equal hits that could not prove they are this account's.
 */
private data class WebShelves(
    val soundCloud: List<MusicTrack> = emptyList(),
    val bandcamp: List<MusicTrack> = emptyList(),
    val soundCloudSameName: List<MusicTrack> = emptyList(),
    val bandcampSameName: List<MusicTrack> = emptyList(),
)

/** Everything other than YouTube Music knows about one artist, for either artist page. */
@Immutable
data class ArtistSources(
    val device: DeviceArtist = DeviceArtist(),
    val soundCloud: List<MusicTrack> = emptyList(),
    val bandcamp: List<MusicTrack> = emptyList(),
    /** The artist's YouTube Music page, looked up only for a page opened from the device library. */
    val youTube: FavouriteArtist? = null,
    /**
     * Web hits whose credit names this artist but which failed the account check an id-backed
     * page requires (ULTRA-036 T6): a namesake's or an impersonator's upload stays out of the
     * main shelves above and lands here, for a shelf that says so rather than mixing them in.
     */
    val soundCloudSameName: List<MusicTrack> = emptyList(),
    val bandcampSameName: List<MusicTrack> = emptyList(),
)

/**
 * One artist across every source: what the device library files under them (Flow's own downloads
 * left out, since they are the YouTube songs the page already shows), and the SoundCloud
 * uploads and Bandcamp tracks that credit them. The device part follows the library as it changes.
 * The web part is read once, the first time its shelves scroll into view, and keeps only songs
 * whose credit names this artist, so a namesake's or a fan's upload with the name in its title
 * stays out. On a page that knows its own account id (a YouTube channel, a Bandcamp band) a web
 * hit must also prove it belongs to that account to reach the main shelves; name-equal hits that
 * cannot are kept apart as same-name shelves (see [shelfAdmission]). A page opened from the
 * device library also looks up the artist's YouTube Music page.
 */
@HiltViewModel
class ArtistSourcesViewModel
    @Inject
    constructor(
        deviceMusic: DeviceMusic,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
        private val catalog: FavouriteArtistCatalog,
    ) : ViewModel() {
        private val ask = MutableStateFlow(ArtistAsk())
        private val web = MutableStateFlow(WebShelves())
        private val youTube = MutableStateFlow<FavouriteArtist?>(null)
        private var webJob: Job? = null
        private var youTubeJob: Job? = null
        private var webRead = false

        /** Set once the web shelves have come into view, so an artist shown after that is read at once. */
        private var webWanted = false

        private val device =
            combine(deviceMusic.library, ask) { music, asked ->
                if (asked.name.isBlank() && asked.deviceKey == null) return@combine DeviceArtist()
                deviceArtist(music, asked.deviceKey ?: localArtistKey(asked.name))
            }.flowOn(Dispatchers.Default)

        val sources: StateFlow<ArtistSources> =
            combine(device, web, youTube) { onDevice, shelves, page ->
                ArtistSources(
                    device = onDevice,
                    soundCloud = shelves.soundCloud,
                    bandcamp = shelves.bandcamp,
                    youTube = page,
                    soundCloudSameName = shelves.soundCloudSameName,
                    bandcampSameName = shelves.bandcampSameName,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), ArtistSources())

        /**
         * Shows [name]. [deviceKey] names the device artist when the page came from the device library,
         * whose key the shown name may not fold to; [findOnYouTube] looks up their YouTube Music page.
         * [youTubeChannelId] is the page's channel on a YouTube Music artist page and [bandcampBandId]
         * its band on a Bandcamp page; either makes the page id-backed, so web hits must prove their
         * account before they reach the main shelves (see [shelfAdmission]). A device page passes neither.
         */
        fun show(
            name: String,
            deviceKey: String? = null,
            findOnYouTube: Boolean = false,
            youTubeChannelId: String? = null,
            bandcampBandId: Long? = null,
        ) {
            val next =
                ArtistAsk(
                    name = name.trim(),
                    deviceKey = deviceKey,
                    youTubeChannelId = youTubeChannelId?.trim()?.takeIf(String::isNotEmpty),
                    bandcampBandId = bandcampBandId,
                )
            if (ask.value == next) return
            ask.value = next
            webJob?.cancel()
            youTubeJob?.cancel()
            webRead = false
            web.value = WebShelves()
            youTube.value = null
            if (findOnYouTube && next.name.isNotEmpty()) {
                youTubeJob = viewModelScope.launch { youTube.value = quietly { youTubePage(next.name) } }
            }
            if (webWanted) loadWeb()
        }

        /** Reads SoundCloud and Bandcamp for the shown artist, once per artist. */
        fun loadWeb() {
            webWanted = true
            val asked = ask.value
            val name = asked.name
            if (name.isEmpty() || webRead) return
            webRead = true
            webJob =
                viewModelScope.launch {
                    coroutineScope {
                        // Admission is worked out from the ask this read started for, so a page
                        // change mid-read cannot shelve the old artist's hits under the new one.
                        fun admit(found: List<SourceSong>): ShelfAdmission =
                            shelfAdmission(
                                artist = name,
                                found = found,
                                youTubeChannelId = asked.youTubeChannelId,
                                bandcampBandId = asked.bandcampBandId,
                            )
                        val onSoundCloud =
                            async {
                                quietly { admit(soundCloud.search(name, WEB_SEARCH_ROWS)) }
                            }
                        val onBandcamp =
                            async {
                                quietly {
                                    val admission = admit(bandcamp.search(name, detailed = 0))

                                    // Each shelf earns the detailed read for its first rows, so a
                                    // same-name card carries the same length and artwork fallback
                                    // as a main-shelf one; the cap bounds the extra reads.
                                    suspend fun detailedFirst(songs: List<SourceSong>): List<SourceSong> =
                                        bandcamp.detailed(songs.take(BANDCAMP_DETAILED)) + songs.drop(BANDCAMP_DETAILED)
                                    admission.copy(
                                        main = detailedFirst(admission.main),
                                        sameName = detailedFirst(admission.sameName),
                                    )
                                }
                            }
                        val soundCloudRead = onSoundCloud.await()
                        val bandcampRead = onBandcamp.await()
                        // Fork: a search that failed (offline, a timeout) reads again the next time the shelves come into view.
                        if (soundCloudRead == null || bandcampRead == null) webRead = false
                        val soundCloudShelves = soundCloudRead ?: ShelfAdmission.EMPTY
                        val bandcampShelves = bandcampRead ?: ShelfAdmission.EMPTY
                        web.value =
                            WebShelves(
                                soundCloud = soundCloudShelves.main.tracks(),
                                bandcamp = bandcampShelves.main.tracks(),
                                soundCloudSameName = soundCloudShelves.sameName.tracks(),
                                bandcampSameName = bandcampShelves.sameName.tracks(),
                            )
                    }
                }
        }

        /** The YouTube Music artist whose name is this one's, ignoring case, accents and punctuation. */
        private suspend fun youTubePage(name: String): FavouriteArtist? = youTubeLinkTarget(name, catalog.search(name))

        private suspend fun <T> quietly(read: suspend () -> T): T? =
            try {
                read()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
    }

/** The songs among [found] whose credit names [artist]: the artist alone, or among the credited. */
internal fun credited(
    artist: String,
    found: List<SourceSong>,
): List<SourceSong> = found.filter { SongIdentity.sameArtist(artist, it.artist) }

/**
 * One search's hits split for the shelves: [main] may be shown as this artist's, [sameName] only
 * as a namesake's. Both passed the name test ([credited]); what divides them is account proof.
 */
internal data class ShelfAdmission(
    val main: List<SourceSong>,
    val sameName: List<SourceSong>,
) {
    companion object {
        val EMPTY: ShelfAdmission = ShelfAdmission(emptyList(), emptyList())
    }
}

/**
 * Splits [found] for an artist page showing [artist].
 *
 * A page with no account id (a device page) admits every name-equal hit to [ShelfAdmission.main],
 * as before. An id-backed page ([youTubeChannelId] or [bandcampBandId] given) is stricter: a hit
 * reaches main only when it also proves its account — for Bandcamp, the band id inside its song
 * id equals the page's band. SoundCloud song ids carry no user id and web songs carry no YouTube
 * channel id, so on an id-backed page those hits cannot prove an account and land in
 * [ShelfAdmission.sameName] when their name matches, rather than mixing into the artist's shelf
 * beside a namesake's or an impersonator's upload. Hits whose name does not match stay out of both.
 */
internal fun shelfAdmission(
    artist: String,
    found: List<SourceSong>,
    youTubeChannelId: String? = null,
    bandcampBandId: Long? = null,
): ShelfAdmission {
    val named = credited(artist, found)
    if (youTubeChannelId.isNullOrBlank() && bandcampBandId == null) return ShelfAdmission(main = named, sameName = emptyList())
    val (main, sameName) =
        named.partition { hit ->
            bandcampBandId != null && ExternalMusicIds.bandcampIds(hit.id)?.first == bandcampBandId
        }
    return ShelfAdmission(main = main, sameName = sameName)
}

/**
 * The YouTube Music artist a device page links to: the first search hit whose name is this
 * one's, ignoring case, accents and punctuation. Kept first-hit on purpose: a hit carries only
 * a channel id and a name, so choosing among same-named channels by catalog overlap would mean
 * fetching every candidate's page — the link can still name a namesake, and is a link, not a shelf.
 */
internal fun youTubeLinkTarget(
    name: String,
    hits: List<FavouriteArtist>,
): FavouriteArtist? {
    val wanted = SongIdentity.nameKey(name)
    return hits.firstOrNull { SongIdentity.nameKey(it.name) == wanted }
}

private fun List<SourceSong>.tracks(): List<MusicTrack> = take(WEB_SHELF).map(SourceSong::toMusicTrack).distinctBy { it.videoId }

/**
 * The device artist [key]: the albums filed under them, newest first, and their other songs, those
 * on someone else's album or on none. Empty when the device has nothing by them.
 */
internal fun deviceArtist(
    music: LocalMusicLibrary,
    key: String,
): DeviceArtist {
    val artist = music.artist(key) ?: return DeviceArtist()
    val albums = music.albumsByArtist(key).sortedWith(compareByDescending<LocalAlbum> { it.year ?: 0 }.thenBy(LocalAlbum::sortKey))
    val albumKeys = albums.mapTo(HashSet(), LocalAlbum::key)
    return DeviceArtist(
        key = key,
        albums = albums,
        songs = artist.songs.filter { it.albumKey !in albumKeys }.map(LocalSong::track),
    )
}
