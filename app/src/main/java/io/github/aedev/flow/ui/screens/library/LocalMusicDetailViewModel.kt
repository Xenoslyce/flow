package io.github.aedev.flow.ui.screens.library

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalArtist
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.hiddenReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * One artist or album of the device library, rebuilt from the same library and the same rules the
 * Local media page uses, so a page opened by key always shows the current songs.
 */
@HiltViewModel
class LocalMusicDetailViewModel
    @Inject
    constructor(
        private val repository: LocalMediaRepository,
        private val preferences: LocalMediaPreferences,
    ) : ViewModel() {
        private val library =
            combine(repository.library, preferences.settings) { library, settings ->
                LocalMusicLibrary.fromItems(library.music.filter { it.hiddenReason(settings) == null }, settings.pinnedArtistNames)
            }.flowOn(Dispatchers.Default)

        fun artist(key: String): Flow<LocalArtist?> =
            library
                .map { music -> music.artists.firstOrNull { it.key == key } }
                .distinctUntilChanged()

        fun album(key: String): Flow<LocalAlbum?> =
            library
                .map { music -> music.albums.firstOrNull { it.key == key } }
                .distinctUntilChanged()
    }
