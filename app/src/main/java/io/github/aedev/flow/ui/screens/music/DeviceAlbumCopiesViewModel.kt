package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.DeviceMusic
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.music.identity.SongIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val SHARING_TIMEOUT_MS = 5_000L

/**
 * The device library's copies of one streaming album: albums whose title matches, its edition left
 * aside ("Deluxe", "Expanded"), and whose artist is the streaming album's. Follows the library as it
 * changes; nothing is read until an album is asked about. Flow's own downloads are the album's
 * YouTube songs, not a copy.
 */
@HiltViewModel
class DeviceAlbumCopiesViewModel
    @Inject
    constructor(
        deviceMusic: DeviceMusic,
    ) : ViewModel() {
        private val asked = MutableStateFlow<Pair<String, String>?>(null)

        val copies: StateFlow<List<LocalAlbum>> =
            combine(deviceMusic.library, asked) { music, album ->
                if (album == null) return@combine emptyList()
                deviceCopies(music.albums, album.first, album.second)
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), emptyList())

        fun find(
            title: String,
            artist: String,
        ) {
            if (title.isNotBlank()) asked.value = title.trim() to artist.trim()
        }
    }

/** The albums among [albums] that are copies of the streaming album [title] by [artist]. */
internal fun deviceCopies(
    albums: List<LocalAlbum>,
    title: String,
    artist: String,
): List<LocalAlbum> {
    val wanted = editionless(title)
    if (wanted.isEmpty()) return emptyList()
    return albums.filter { album ->
        editionless(album.title) == wanted && (artist.isBlank() || SongIdentity.sameArtist(artist, album.artist))
    }
}

/** A title's key with a trailing edition in brackets left off: "Whole Lotta Red (Deluxe)" is "whole lotta red". */
private fun editionless(title: String): String {
    // Fork: every trailing group comes off ("(Deluxe) [Explicit]"), and a dashed edition too ("- Deluxe Edition").
    var bare = title.replace(DashedEdition, "")
    while (true) {
        val next = bare.replace(TrailingEdition, "")
        if (next == bare) break
        bare = next
    }
    return SongIdentity.nameKey(bare)
}

private val TrailingEdition = Regex("""\s*[(\[][^()\[\]]*[)\]]\s*$""")
private val DashedEdition =
    Regex("""\s+[-–]\s+[^-–]*\b(edition|deluxe|remaster(ed)?|expanded|anniversary)\b[^-–]*$""", RegexOption.IGNORE_CASE)
