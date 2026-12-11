package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.hiddenReason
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
 * changes; nothing is read until an album is asked about.
 */
@HiltViewModel
class DeviceAlbumCopiesViewModel
    @Inject
    constructor(
        localRepository: LocalMediaRepository,
        localPreferences: LocalMediaPreferences,
    ) : ViewModel() {
        private val asked = MutableStateFlow<Pair<String, String>?>(null)

        val copies: StateFlow<List<LocalAlbum>> =
            combine(localRepository.library, localPreferences.settings, asked) { library, settings, album ->
                if (album == null) return@combine emptyList()
                val music =
                    LocalMusicLibrary.fromItems(
                        library.music.filter { it.hiddenReason(settings) == null },
                        settings.pinnedArtistNames,
                    )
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
private fun editionless(title: String): String = SongIdentity.nameKey(title.replace(TrailingEdition, ""))

private val TrailingEdition = Regex("""\s*[(\[][^()\[\]]*[)\]]\s*$""")
