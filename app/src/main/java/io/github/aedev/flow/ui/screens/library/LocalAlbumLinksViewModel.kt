package io.github.aedev.flow.ui.screens.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.AlbumItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A device album's release on YouTube Music, for the row that opens it. */
@Immutable
data class StreamingAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
)

/**
 * Looks up a device album's release on YouTube Music: an album search for its artist and title,
 * keeping only a release whose title and artist match the device album's, so an unreleased album
 * or a namesake's finds nothing and the page shows no row.
 */
@HiltViewModel
class LocalAlbumLinksViewModel
    @Inject
    constructor() : ViewModel() {
        private val found = MutableStateFlow<StreamingAlbum?>(null)
        private var asked: Pair<String, String>? = null
        private var job: Job? = null

        val youTube: StateFlow<StreamingAlbum?> = found.asStateFlow()

        fun find(
            title: String,
            artist: String,
        ) {
            val ask = title.trim() to artist.trim()
            if (ask == asked || ask.first.isEmpty()) return
            asked = ask
            job?.cancel()
            found.value = null
            job =
                viewModelScope.launch {
                    val results =
                        YouTube
                            .search("${ask.second} ${ask.first}".trim(), YouTube.SearchFilter.FILTER_ALBUM)
                            .getOrNull()
                            ?.items
                            .orEmpty()
                            .filterIsInstance<AlbumItem>()
                    found.value = streamingAlbum(results, ask.first, ask.second)
                }
        }
    }

/** The first of [results] titled [title] and crediting [artist], ignoring case, accents and punctuation. */
internal fun streamingAlbum(
    results: List<AlbumItem>,
    title: String,
    artist: String,
): StreamingAlbum? {
    val wanted = SongIdentity.nameKey(title)
    return results
        .firstOrNull { album ->
            val credit = album.artists.orEmpty().joinToString(", ") { it.name }
            SongIdentity.nameKey(album.title) == wanted && (artist.isBlank() || SongIdentity.sameArtist(artist, credit))
        }?.let { StreamingAlbum(it.browseId, it.title, it.artists.orEmpty().joinToString(", ") { a -> a.name }, it.thumbnail) }
}
