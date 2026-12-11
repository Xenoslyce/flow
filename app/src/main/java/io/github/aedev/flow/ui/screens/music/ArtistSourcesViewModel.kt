package io.github.aedev.flow.ui.screens.music

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.localArtistKey
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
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

/** Which artist the page asked about, and under which device key, when the page already knows it. */
private data class ArtistAsk(
    val name: String = "",
    val deviceKey: String? = null,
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

/** Everything other than YouTube Music knows about one artist, for either artist page. */
@Immutable
data class ArtistSources(
    val device: DeviceArtist = DeviceArtist(),
    val soundCloud: List<MusicTrack> = emptyList(),
    val bandcamp: List<MusicTrack> = emptyList(),
    /** The artist's YouTube Music page, looked up only for a page opened from the device library. */
    val youTube: FavouriteArtist? = null,
)

/**
 * One artist across every source: what the device library files under them, and the SoundCloud
 * uploads and Bandcamp tracks that credit them. The device part follows the library as it changes.
 * The web part is read once, the first time its shelves scroll into view, and keeps only songs
 * whose credit names this artist, so a namesake's or a fan's upload with the name in its title
 * stays out. A page opened from the device library also looks up the artist's YouTube Music page.
 */
@HiltViewModel
class ArtistSourcesViewModel
    @Inject
    constructor(
        localRepository: LocalMediaRepository,
        localPreferences: LocalMediaPreferences,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
        private val catalog: FavouriteArtistCatalog,
    ) : ViewModel() {
        private val ask = MutableStateFlow(ArtistAsk())
        private val web = MutableStateFlow<Pair<List<MusicTrack>, List<MusicTrack>>>(emptyList<MusicTrack>() to emptyList())
        private val youTube = MutableStateFlow<FavouriteArtist?>(null)
        private var webJob: Job? = null
        private var youTubeJob: Job? = null
        private var webRead = false

        /** Set once the web shelves have come into view, so an artist shown after that is read at once. */
        private var webWanted = false

        private val device =
            combine(localRepository.library, localPreferences.settings, ask) { library, settings, asked ->
                if (asked.name.isBlank() && asked.deviceKey == null) return@combine DeviceArtist()
                val music =
                    LocalMusicLibrary.fromItems(
                        library.music.filter { it.hiddenReason(settings) == null },
                        settings.pinnedArtistNames,
                    )
                deviceArtist(music, asked.deviceKey ?: localArtistKey(asked.name))
            }.flowOn(Dispatchers.Default)

        val sources: StateFlow<ArtistSources> =
            combine(device, web, youTube) { onDevice, (onSoundCloud, onBandcamp), page ->
                ArtistSources(onDevice, onSoundCloud, onBandcamp, page)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), ArtistSources())

        /**
         * Shows [name]. [deviceKey] names the device artist when the page came from the device library,
         * whose key the shown name may not fold to; [findOnYouTube] looks up their YouTube Music page.
         */
        fun show(
            name: String,
            deviceKey: String? = null,
            findOnYouTube: Boolean = false,
        ) {
            val next = ArtistAsk(name.trim(), deviceKey)
            if (ask.value == next) return
            ask.value = next
            webJob?.cancel()
            youTubeJob?.cancel()
            webRead = false
            web.value = emptyList<MusicTrack>() to emptyList()
            youTube.value = null
            if (findOnYouTube && next.name.isNotEmpty()) {
                youTubeJob = viewModelScope.launch { youTube.value = quietly { youTubePage(next.name) } }
            }
            if (webWanted) loadWeb()
        }

        /** Reads SoundCloud and Bandcamp for the shown artist, once per artist. */
        fun loadWeb() {
            webWanted = true
            val name = ask.value.name
            if (name.isEmpty() || webRead) return
            webRead = true
            webJob =
                viewModelScope.launch {
                    coroutineScope {
                        val onSoundCloud = async { quietly { credited(name, soundCloud.search(name, WEB_SEARCH_ROWS)) }.orEmpty() }
                        val onBandcamp =
                            async {
                                quietly {
                                    val found = credited(name, bandcamp.search(name, detailed = 0))
                                    bandcamp.detailed(found.take(BANDCAMP_DETAILED)) + found.drop(BANDCAMP_DETAILED)
                                }.orEmpty()
                            }
                        web.value = onSoundCloud.await().tracks() to onBandcamp.await().tracks()
                    }
                }
        }

        /** The YouTube Music artist whose name is this one's, ignoring case, accents and punctuation. */
        private suspend fun youTubePage(name: String): FavouriteArtist? {
            val wanted = SongIdentity.nameKey(name)
            return catalog.search(name).firstOrNull { SongIdentity.nameKey(it.name) == wanted }
        }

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
