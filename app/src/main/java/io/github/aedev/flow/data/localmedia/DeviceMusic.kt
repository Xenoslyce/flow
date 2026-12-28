package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import javax.inject.Inject
import javax.inject.Singleton

private const val STOP_TIMEOUT_MS = 5_000L

/**
 * Fork: the viewer's own songs as every page outside the music tab reads them: the device's music
 * without the files the viewer hid and without Flow's own downloads, which are YouTube songs and
 * show as those. One library is kept while anything reads it, so the artist, album and search pages
 * open together without each folding the device again.
 */
@Singleton
class DeviceMusic
    @Inject
    constructor(
        private val repository: LocalMediaRepository,
        preferences: LocalMediaPreferences,
        downloads: DownloadManager,
        @param:ApplicationScope scope: CoroutineScope,
    ) {
        val library: Flow<LocalMusicLibrary> =
            combine(repository.library, preferences.settings, downloads.downloadedTracks) { library, settings, rows ->
                val shown = library.music.filter { it.hiddenReason(settings) == null }
                LocalMusicLibrary.fromItems(FlowDownloadFiles(rows).viewersOwn(shown), settings.pinnedArtistNames)
            }.flowOn(Dispatchers.Default)
                .shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS, replayExpirationMillis = 0), replay = 1)

        /**
         * Fork (Dec 27): the device's songs as music search reads them, Flow's own downloads included. Search has no other
         * place a downloaded song turns up when YouTube's answer doesn't carry it, so a song the owner downloaded once (an
         * unreleased track, a SoundCloud find) went missing from search.
         */
        val searchable: Flow<LocalMusicLibrary> =
            combine(repository.library, preferences.settings) { library, settings ->
                LocalMusicLibrary.fromItems(library.music.filter { it.hiddenReason(settings) == null }, settings.pinnedArtistNames)
            }.flowOn(Dispatchers.Default)
                .shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS, replayExpirationMillis = 0), replay = 1)

        /** Fork (Dec 27): reads the device again, as after access to its files was granted. */
        fun refresh() = repository.refresh()
    }
