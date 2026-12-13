package io.github.aedev.flow.ui.screens.music

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.LyricsAnimationStyle
import io.github.aedev.flow.data.local.LyricsBackgroundStyle
import io.github.aedev.flow.data.local.LyricsGlow
import io.github.aedev.flow.data.local.NamedMusicQueueStore
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.localmedia.LocalLyricsReader
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.lyrics.LyricsCandidate
import io.github.aedev.flow.data.lyrics.LyricsHelper
import io.github.aedev.flow.data.lyrics.MusicVideoLyricsTiming
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.model.MUSIC_GENRE_SOURCE_PREFIX
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.displayTitle
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.data.newmusic.MusicArtistLookup
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.OffYouTubeLikes
import io.github.aedev.flow.data.recommendation.music.onRepeatShelf
import io.github.aedev.flow.data.recommendation.music.station.StationDepth
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.data.recommendation.music.station.StationReach
import io.github.aedev.flow.data.recommendation.music.station.StationSeed
import io.github.aedev.flow.data.recommendation.music.station.StationStart
import io.github.aedev.flow.data.scrobble.Scrobbler
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.PlaybackTarget
import io.github.aedev.flow.player.musicvideo.MusicVideoSwitch
import io.github.aedev.flow.player.orderForBlend
import io.github.aedev.flow.player.radio.RadioCopySwitch
import io.github.aedev.flow.ui.components.music.sheet.resolveTrackArtists
import io.github.aedev.flow.ui.components.musicplayer.queue.QueueSwipes
import io.github.aedev.flow.ui.components.musicplayer.queue.SavedQueueChoice
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

@HiltViewModel
class MusicPlayerViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val playlistRepository: PlaylistRepository,
        private val downloadManager: DownloadManager,
        private val likedVideosRepository: LikedVideosRepository,
        private val viewHistory: ViewHistory,
        private val musicBrain: MusicBrainEngine,
        private val namedQueueStore: NamedMusicQueueStore,
        private val scrobbler: Scrobbler,
        private val lyricsHelper: LyricsHelper,
        private val artistLookup: MusicArtistLookup,
        private val videoSwitch: MusicVideoSwitch,
        private val stationEngine: StationEngine,
        private val offYouTubeLikes: OffYouTubeLikes,
        localLyrics: LocalLyricsReader,
        videoLyricsTiming: MusicVideoLyricsTiming,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(MusicPlayerUiState())
        val uiState: StateFlow<MusicPlayerUiState> = _uiState.asStateFlow()

        /** Saved queues for the header picker; stable across playback changes so the actions object stays put. */
        val namedQueueOptions: StateFlow<List<SavedQueueChoice>> =
            _uiState
                .map { state ->
                    state.namedQueues.queues.map { queue ->
                        SavedQueueChoice(queue.id, queue.name, queue.tracks.size)
                    }
                }.distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        /**
         * Playback position is kept out of [MusicPlayerUiState] on purpose. It changes several times a
         * second, and folding it into the screen state made every position tick emit a fresh copy of a
         * 25-field object — invalidating the whole player screen to move a seek bar.
         */
        private val _currentPositionMs = MutableStateFlow(0L)
        val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

        private val playerPreferences = PlayerPreferences(context)

        internal val queueSwipes: StateFlow<QueueSwipes> =
            combine(playerPreferences.queueSwipeLeftAction, playerPreferences.queueSwipeRightAction, ::QueueSwipes)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QueueSwipes())

        /** Whether removing a download asks first, as the Downloads menus do; a swipe never does. */
        val downloadsConfirmDelete: StateFlow<Boolean> =
            playerPreferences.downloadsConfirmDelete.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

        private var isInitialized = false
        private var loadTrackJob: kotlinx.coroutines.Job? = null
        private val seekGuard = MusicSeekGuard()
        private val radioSwitch = MusicRadioSwitch(viewModelScope, _uiState, playerPreferences)
        private val playStart = MusicPlayStart(downloadManager, viewHistory, playerPreferences, playlistRepository)
        private val lyrics =
            MusicPlayerLyrics(
                context,
                viewModelScope,
                _uiState,
                lyricsHelper,
                playerPreferences,
                localLyrics,
                downloadManager::getDownloadedTrackPath,
                videoLyricsTiming,
            )

        init {
            lyrics.publishShownLyrics()
        }

        private val trackActions =
            MusicPlayerTrackActions(
                context,
                viewModelScope,
                _uiState,
                playlistRepository,
                likedVideosRepository,
                downloadManager,
                musicBrain,
                playerPreferences,
                scrobbler,
                stationEngine,
                offYouTubeLikes,
            )

        init {
            EnhancedMusicPlayerManager.initialize(context, downloadManager::isDownloaded)
            EnhancedMusicPlayerManager.setSkipStoredReader(playStart::skipStored)
            initializeObservers()
            viewModelScope.launch {
                playerPreferences.lyricsTextAlign.collect { align ->
                    _uiState.update { it.copy(lyricsTextAlign = align) }
                }
            }
            radioSwitch.observe()
        }

        private fun initializeObservers() {
            if (isInitialized) return
            isInitialized = true

            viewModelScope.launch {
                EnhancedMusicPlayerManager.playerEvents.collect { event ->
                    when (event) {
                        is EnhancedMusicPlayerManager.PlayerEvent.RequestPlayTrack -> {
                            // Fork: an entry of the queue playing, from a queue tap or a skip that had to rebuild.
                            loadAndPlayTrack(
                                event.track,
                                EnhancedMusicPlayerManager.queue.value.ifEmpty { _uiState.value.queue },
                                fromQueue = true,
                            )
                        }

                        is EnhancedMusicPlayerManager.PlayerEvent.RequestToggleLike -> {
                            toggleLike()
                        }

                        is EnhancedMusicPlayerManager.PlayerEvent.SkippedOnPlayer -> {
                            loadTrackJob?.cancel()
                            _uiState.update { it.copy(isLoading = false, error = null) }
                            viewModelScope.launch(PerformanceDispatcher.diskIO) { playStart.recordSkip(event.track) }
                        }
                    }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.playerState.collect { playerState ->
                    _uiState.update {
                        it.copy(
                            isPlaying = playerState.isPlaying,
                            isBuffering = playerState.isBuffering,
                            playWhenReady = playerState.playWhenReady,
                            duration = playerState.duration,
                        )
                    }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.currentPosition.collect { position ->
                    seekGuard.accept(position)?.let { acceptedPosition ->
                        _currentPositionMs.value = acceptedPosition
                    }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.currentTrack.collect { track ->
                    _uiState.update {
                        it.copy(
                            currentTrack = track,
                            lyrics = null,
                            syncedLyrics = emptyList(),
                            // Fix: Reset duration and position to prevent showing previous track's info
                            duration = if (track != null) track.duration * 1000L else 0L,
                        )
                    }
                    _currentPositionMs.value = 0L
                    track?.let {
                        checkIfFavorite(it.videoId)
                        lyrics.onSongChanged(it)
                        fetchRelatedContent(it.videoId)
                    }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.playingFrom.collect { source ->
                    _uiState.update { it.copy(playingFrom = source) }
                }
            }

            viewModelScope.launch {
                downloadManager.downloadedTracks.collect { tracks ->
                    val ids = tracks.map { it.track.videoId }.toSet()
                    _uiState.update { it.copy(downloadedTrackIds = ids) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.queue.collect { queue ->
                    _uiState.update { it.copy(queue = queue) }
                }
            }

            viewModelScope.launch {
                namedQueueStore.queues.collect { queues ->
                    _uiState.update { it.copy(namedQueues = queues) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.currentQueueIndex.collect { index ->
                    _uiState.update { it.copy(currentQueueIndex = index) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.shuffleEnabled.collect { enabled ->
                    _uiState.update { it.copy(shuffleEnabled = enabled) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.repeatMode.collect { mode ->
                    _uiState.update { it.copy(repeatMode = mode) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.automixItems.collect { automix ->
                    _uiState.update { it.copy(autoplaySuggestions = automix) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.radioReasons.collect { reasons ->
                    _uiState.update { it.copy(radioReasons = reasons) }
                }
            }

            viewModelScope.launch {
                EnhancedMusicPlayerManager.radioLoading.collect { loading ->
                    _uiState.update { it.copy(isRadioLoading = loading) }
                }
            }
        }

        private var favoriteJob: Job? = null

        private fun checkIfFavorite(videoId: String) {
            favoriteJob?.cancel()
            favoriteJob =
                viewModelScope.launch {
                    likedVideosRepository.getLikeState(videoId).collect { state ->
                        val isLiked = state == "LIKED"
                        _uiState.update { it.copy(isLiked = isLiked) }
                        EnhancedMusicPlayerManager.setLiked(isLiked)
                    }
                }
        }

        fun playLocalMusic(
            track: MusicTrack,
            queue: List<MusicTrack>,
            localUris: Map<String, Uri>,
            asRadio: Boolean = false,
            sourceName: String? = null,
        ) {
            loadTrackJob?.cancel()
            val label = sourceName?.trim()?.takeIf { it.isNotEmpty() } ?: context.getString(R.string.local_media_title)
            loadTrackJob =
                viewModelScope.launch {
                    val activeQueue = if (queue.isNotEmpty()) queue else listOf(track)
                    _uiState.update {
                        it.copy(
                            currentTrack = track,
                            isLoading = false,
                            error = null,
                            playingFrom = label,
                        )
                    }
                    val startPositionMs = playStart.resumePosition(track)
                    EnhancedMusicPlayerManager.pendingRadioSeedId = track.videoId.takeIf { asRadio }
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        EnhancedMusicPlayerManager.playTrack(
                            track = track,
                            audioUrl = localUris[track.videoId]?.toString() ?: "",
                            queue = activeQueue,
                            startPositionMs = startPositionMs,
                            sourceName = label,
                            localUriOverrides = localUris,
                        )
                    }
                    launch(PerformanceDispatcher.diskIO) { playStart.recordStart(track) }
                }
        }

        private fun isLocalMediaId(id: String?): Boolean = LocalMediaIds.isLocal(id)

        private fun isLoadedInPlayer(videoId: String): Boolean {
            val player = EnhancedMusicPlayerManager.player ?: return false
            val state = player.playbackState
            return EnhancedMusicPlayerManager.currentTrack.value?.videoId == videoId &&
                (state == Player.STATE_READY || state == Player.STATE_BUFFERING)
        }

        fun loadAndPlayTrack(
            track: MusicTrack,
            queue: List<MusicTrack> = emptyList(),
            sourceName: String? = null,
            asRadio: Boolean = false,
            startPositionMs: Long? = null,
            radioPlaylistId: String? = null,
            keepMixedQueue: Boolean = false,
            // Fork: an entry of the queue playing. The queue stays whole, streamed songs around a device
            // file included, under the name it has, so the radio's Up next stays where it was.
            fromQueue: Boolean = false,
        ) {
            // Tapping the song that is already loaded, from any list, keeps it going instead of
            // fetching and restarting it; a paused one resumes. The queue is left as it is.
            if (!asRadio && isLoadedInPlayer(track.videoId)) {
                EnhancedMusicPlayerManager.play()
                return
            }
            if (isLocalMediaId(track.videoId)) {
                // A file on this device plays here, which ends driving another device.
                EnhancedMusicPlayerManager.pendingRadioPlaylistId = null
                PlaybackTarget.current?.release()
                val localUris = (queue + track).mapNotNull { t -> LocalMediaIds.audioUri(t.videoId)?.let { t.videoId to it } }.toMap()
                // A saved queue or a station keeps its online songs around the device files, and its name.
                val startQueue = if (keepMixedQueue || fromQueue) queue else queue.filter { isLocalMediaId(it.videoId) }
                val label = if (fromQueue) EnhancedMusicPlayerManager.playingFrom.value else sourceName.takeIf { keepMixedQueue }
                playLocalMusic(track, startQueue, localUris, asRadio = asRadio, sourceName = label)
                return
            }
            // A SoundCloud or Bandcamp song plays here: another device would look its id up on YouTube.
            val external = ExternalMusicIds.isExternal(track.videoId)
            PlaybackTarget.current?.takeUnless { external }?.let { remote ->
                val ids = queue.ifEmpty { listOf(track) }.map { it.videoId }
                return remote.play(ids, ids.indexOf(track.videoId).coerceAtLeast(0), music = true)
            }
            loadTrackJob?.cancel()
            // Genre-scoped surfaces tag their source; the genre becomes listen
            // context for this queue and is stripped from the display label.
            // Any non-tagged queue start clears the previous context.
            val contextGenre =
                if (fromQueue) {
                    EnhancedMusicPlayerManager.playContextGenre
                } else {
                    sourceName
                        ?.trim()
                        ?.takeIf { it.startsWith(MUSIC_GENRE_SOURCE_PREFIX) }
                        ?.removePrefix(MUSIC_GENRE_SOURCE_PREFIX)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }
            EnhancedMusicPlayerManager.playContextGenre = contextGenre
            val displaySourceName = contextGenre ?: sourceName
            val queueName = EnhancedMusicPlayerManager.playingFrom.value.takeIf { fromQueue }
            loadTrackJob =
                viewModelScope.launch {
                    val finalSourceName = queueName ?: musicSourceLabel(context, displaySourceName, track)
                    val activeQueue = if (queue.isNotEmpty()) queue else listOf(track)
                    // A download wins over a feed episode's own address.
                    val localUriOverrides = MusicPlayStart.directAudioUris(activeQueue) + playStart.downloadedUris(activeQueue)
                    val startAtMs = startPositionMs?.takeIf { it > 0L } ?: playStart.resumePosition(track)

                    // ─── PHASE 1: Instant start ───────────────────────────────────────────
                    _uiState.update {
                        it.copy(
                            currentTrack = track,
                            isLoading = true,
                            error = null,
                            playingFrom = finalSourceName,
                        )
                    }

                    // Flagged as late as possible: the service consumes the seed on the next
                    // playlist change, and an unrelated advance during the lookup above would
                    // otherwise eat it.
                    EnhancedMusicPlayerManager.pendingRadioSeedId = track.videoId.takeIf { asRadio }
                    EnhancedMusicPlayerManager.pendingRadioPlaylistId = radioPlaylistId.takeIf { asRadio }

                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        EnhancedMusicPlayerManager.playTrack(
                            track = track,
                            audioUrl = "music://${track.videoId}",
                            queue = activeQueue,
                            startPositionMs = startAtMs,
                            sourceName = finalSourceName,
                            localUriOverrides = localUriOverrides,
                        )
                    }

                    // Player is now buffering — clear loading indicator so artwork etc. show
                    _uiState.update { it.copy(isLoading = false) }

                    // ─── PHASE 2: Background — does NOT block audio ───────────────────────
                    supervisorScope {
                        launch(PerformanceDispatcher.networkIO) {
                            if (!external && !localUriOverrides.containsKey(track.videoId) &&
                                !downloadManager.isCachedForOffline(track.videoId)
                            ) {
                                EnhancedMusicPlayerManager.resolveStreamUrl(track.videoId)
                            }
                        }

                        launch(PerformanceDispatcher.diskIO) {
                            playlistRepository.addToHistory(track)
                            playStart.recordStart(track)
                        }

                        // Single-track queues need no special automix fill: the service
                        // seeds the radio pool for every new queue context.
                    }
                }
        }

        /** The song's credited artists, looked up once when the track kept only the first one. */
        suspend fun resolveArtists(track: MusicTrack): List<MusicArtist> =
            resolveTrackArtists(track, artistLookup) { videoId, artists ->
                playlistRepository.updateTrackArtists(videoId, artists)
            }

        /** A YouTube Music link names only the song, so its details are fetched before it plays. */
        suspend fun playFromLink(videoId: String) {
            val track =
                InnertubeMusicService.fetchQueue(videoIds = listOf(videoId)).firstOrNull()
                    ?: MusicTrack(videoId = videoId, title = "", artist = "", thumbnailUrl = "", duration = 0)
            loadAndPlayTrack(track)
        }

        /** Plays a watch playlist such as an artist's shuffle or mix; false when YouTube returned no songs. */
        suspend fun playWatchPlaylist(
            playlistId: String,
            params: String?,
        ): Boolean {
            val tracks = withTimeoutOrNull(10_000L) { InnertubeMusicService.fetchWatchPlaylist(playlistId, params) }.orEmpty()
            loadAndPlayTrack(tracks.firstOrNull() ?: return false, tracks)
            return true
        }

        /** Opens a radio builder id (`RDAT…`) as an endless station. */
        fun playRadioStation(playlistId: String) {
            viewModelScope.launch {
                val endpoint =
                    io.github.aedev.flow.innertube.MusicRadioRequest
                        .playlist(playlistId)
                val tracks =
                    withTimeoutOrNull(10_000L) {
                        InnertubeMusicService.fetchWatchPlaylist(playlistId, endpoint.params)
                    }.orEmpty()
                loadAndPlayTrack(
                    tracks.firstOrNull() ?: return@launch,
                    tracks,
                    asRadio = true,
                    radioPlaylistId = playlistId,
                )
            }
        }

        /** Plays the On Repeat shelf in a shuffled order, as the widget's Shuffle asks. */
        suspend fun shuffleOnRepeat(sourceName: String) {
            val tracks = musicBrain.onRepeatShelf().shuffled()
            loadAndPlayTrack(tracks.firstOrNull() ?: return, tracks, sourceName)
        }

        /**
         * Starts a station seeded from this track alone. The seed is flagged for the service,
         * which would otherwise read a track taken from the playing queue as an in-queue skip
         * and leave the previous station running.
         */
        fun startRadio(track: MusicTrack) {
            if (radioRouteFor(track) == RadioRoute.STATION) {
                // Cleared first, so no stale seed from an earlier request can be claimed while the
                // station gathers, or left behind when it comes back too small to start.
                EnhancedMusicPlayerManager.pendingRadioSeedId = null
                EnhancedMusicPlayerManager.pendingStationSeedId = null
                viewModelScope.launch {
                    val result = startStation(listOf(StationSeed.track(track)), StationDepth.DEFAULT, track)
                    // Too small for a station: the song itself still plays, without a radio claim.
                    if (result is StationStart.TooSmall) loadAndPlayTrack(track)
                }
                return
            }
            loadAndPlayTrack(track, asRadio = true)
        }

        /** A local file seeds a station through the matching song YouTube Music knows. */
        fun canStartRadio(track: MusicTrack): Boolean = track.displayTitle.isNotBlank()

        /** Which station depths [seeds] can fill, read from disk and the connection before anything is fetched. */
        suspend fun stationReach(seeds: List<StationSeed>): StationReach =
            withContext(PerformanceDispatcher.diskIO) { stationEngine.reach(seeds) }

        /** The genre a song's station can start from, or null when the library has none to offer. */
        suspend fun stationGenre(track: MusicTrack): String? = withContext(PerformanceDispatcher.diskIO) { stationEngine.genreFor(track) }

        /**
         * Starts a station without an account (OMEGA Part 14) and plays its first batch through the
         * ordinary play path; the service then feeds its radio pool from the station. A [lead] that
         * is the song already loaded keeps playing from where it is.
         */
        suspend fun startStation(
            seeds: List<StationSeed>,
            depth: StationDepth,
            lead: MusicTrack?,
        ): StationStart {
            val result = withContext(PerformanceDispatcher.networkIO) { stationEngine.start(seeds, depth, lead) }
            if (result is StationStart.Started) {
                val first = result.queue.first()
                val position = if (isLoadedInPlayer(first.videoId)) EnhancedMusicPlayerManager.player?.currentPosition else null
                EnhancedMusicPlayerManager.pendingStationSeedId = first.videoId
                loadAndPlayTrack(
                    track = first,
                    queue = result.queue,
                    sourceName = context.getString(R.string.station_playing_from),
                    asRadio = true,
                    startPositionMs = position,
                    // A station led by a file on the device still plays the streamed songs it picked.
                    keepMixedQueue = true,
                )
            }
            return result
        }

        fun togglePlayPause() {
            EnhancedMusicPlayerManager.togglePlayPause()
        }

        fun play() {
            EnhancedMusicPlayerManager.play()
        }

        fun pause() {
            EnhancedMusicPlayerManager.pause()
        }

        fun moveTrack(
            fromIndex: Int,
            toIndex: Int,
        ) {
            EnhancedMusicPlayerManager.moveMediaItem(fromIndex, toIndex)
        }

        fun saveQueueAs(name: String) {
            val trimmed = name.trim().takeIf { it.isNotBlank() } ?: return
            viewModelScope.launch(Dispatchers.IO) {
                namedQueueStore.create(name = trimmed, tracks = _uiState.value.queue, activate = true)
            }
        }

        /**
         * Switches to a saved queue, under its own name and as a new queue: a running station ends and
         * the radio starts over. When the song playing is in it, that song carries on with the saved
         * queue around it; otherwise the queue plays from its first song.
         */
        fun loadNamedQueue(id: String) {
            viewModelScope.launch {
                val queue = withContext(Dispatchers.IO) { namedQueueStore.load().queue(id) } ?: return@launch
                val first = queue.tracks.firstOrNull() ?: return@launch
                val playing = EnhancedMusicPlayerManager.currentTrack.value
                val keepsPlaying =
                    playing != null &&
                        queue.tracks.any { it.videoId == playing.videoId } &&
                        EnhancedMusicPlayerManager.replaceQueue(
                            queue.tracks,
                            newQueue = true,
                            sourceName = musicSourceLabel(context, queue.name, playing),
                        )
                if (keepsPlaying) {
                    EnhancedMusicPlayerManager.playContextGenre = null
                } else {
                    loadAndPlayTrack(first, queue.tracks, sourceName = queue.name, keepMixedQueue = true)
                }
                withContext(Dispatchers.IO) { namedQueueStore.setActive(id) }
            }
        }

        fun deleteNamedQueue(id: String) {
            viewModelScope.launch(Dispatchers.IO) { namedQueueStore.remove(id) }
        }

        fun playNextFromQueuePosition(index: Int) {
            val current = _uiState.value.currentQueueIndex
            if (index == current) return
            val target = if (index > current) current + 1 else current
            if (index != target) EnhancedMusicPlayerManager.moveMediaItem(index, target)
        }

        fun removeFromQueue(index: Int): EnhancedMusicPlayerManager.RemovedQueueTrack? = EnhancedMusicPlayerManager.removeFromQueue(index)

        fun moveQueueTrackToEnd(index: Int) {
            val lastIndex = _uiState.value.queue.size - 1
            if (index in 0 until lastIndex) EnhancedMusicPlayerManager.moveMediaItem(index, lastIndex)
        }

        fun playNextFromRadio(track: MusicTrack) {
            EnhancedMusicPlayerManager.playNext(track)
            EnhancedMusicPlayerManager.removeAutomixItem(track.videoId)
        }

        fun addRadioTrackToQueue(track: MusicTrack) {
            EnhancedMusicPlayerManager.addToQueue(track)
            EnhancedMusicPlayerManager.removeAutomixItem(track.videoId)
        }

        /**
         * Plays a suggestion by taking it into the queue and jumping to it. Loading it as a track
         * would replace the whole queue with that one song — the sheet is showing what comes next,
         * not an invitation to throw away what the user lined up.
         */
        fun playRadioTrack(track: MusicTrack) {
            addRadioTrackToQueue(track)
            val index = EnhancedMusicPlayerManager.queue.value.indexOfFirst { it.videoId == track.videoId }
            if (index >= 0) EnhancedMusicPlayerManager.playQueuedEntry(index) else loadAndPlayTrack(track)
        }

        fun setEndlessRadioEnabled(enabled: Boolean) = radioSwitch.set(enabled)

        fun selectRadioFilter(filter: io.github.aedev.flow.innertube.models.MusicQueueFilter) =
            EnhancedMusicPlayerManager.applyRadioFilter(filter)

        fun seekTo(position: Long) {
            val duration =
                _uiState.value.duration.takeIf { it > 0 }
                    ?: EnhancedMusicPlayerManager.getDuration().takeIf { it > 0 }
            val target = duration?.let { position.coerceIn(0L, it) } ?: position.coerceAtLeast(0L)
            seekGuard.seekRequested(target)
            EnhancedMusicPlayerManager.seekTo(target)
            _currentPositionMs.value = target
        }

        fun skipToNext() {
            EnhancedMusicPlayerManager.playNext()
        }

        fun skipToPrevious() {
            EnhancedMusicPlayerManager.playPrevious()
        }

        fun playFromQueue(index: Int) {
            EnhancedMusicPlayerManager.playFromQueue(index)
        }

        /**
         * The song whose related list is loaded or loading. The currentTrack collector is the one
         * caller: the kept-composed player content used to ask again every time it came back into
         * the tree, and a swapped-in video asked under its own id, so each advance fetched twice and
         * the two answers raced. Keyed by the song a listen counts toward, swapped or not, and set
         * atomically because the collector and a retry can run on different threads.
         */
        private val relatedKey = AtomicReference<String?>(null)

        fun fetchRelatedContent(videoId: String) {
            val key = videoSwitch.listenId(videoId)
            if (key.isBlank() || isLocalMediaId(key)) return
            if (relatedKey.getAndSet(key) == key) return
            viewModelScope.launch(PerformanceDispatcher.networkIO) {
                _uiState.update { it.copy(isRelatedLoading = true) }
                try {
                    val related =
                        withTimeoutOrNull(10_000L) {
                            YouTubeMusicService.getRelatedMusic(key, 20)
                        } ?: emptyList()
                    // A newer song took over while this one loaded: its own read owns the list.
                    if (relatedKey.get() != key) return@launch
                    if (related.isEmpty()) relatedKey.compareAndSet(key, null)

                    // Related content is display-only here: the radio pool (automix)
                    // is owned by Media3MusicService and must not churn per track.
                    _uiState.update {
                        it.copy(
                            relatedContent = related,
                            isRelatedLoading = false,
                        )
                    }
                } catch (e: Exception) {
                    relatedKey.compareAndSet(key, null)
                    _uiState.update { it.copy(isRelatedLoading = false) }
                }
            }
        }

        fun applyDjOrder() {
            viewModelScope.launch {
                val state = _uiState.value
                // Only what is still to come is reordered; the songs already played keep their places.
                val split = (state.currentQueueIndex + 1).coerceIn(0, state.queue.size)
                val upcoming = state.queue.drop(split)
                if (upcoming.size <= 1) return@launch
                val snapshot = musicBrain.blendSnapshot()
                val ordered =
                    withContext(Dispatchers.Default) {
                        orderForBlend(upcoming, state.currentTrack, snapshot)
                    }
                withContext(Dispatchers.Main.immediate) {
                    EnhancedMusicPlayerManager.replaceQueue(state.queue.take(split) + ordered)
                }
            }
        }

        fun toggleShuffle() {
            EnhancedMusicPlayerManager.toggleShuffle()
        }

        fun toggleRepeat() {
            EnhancedMusicPlayerManager.toggleRepeat()
        }

        fun toggleLike() = trackActions.toggleLike()

        fun toggleLike(track: MusicTrack) = trackActions.toggleLike(track)

        /** This song's own like state, for menus opened on a song that is not the one playing. */
        fun trackLikedState(videoId: String): Flow<Boolean> =
            likedVideosRepository.getLikeState(videoId).map { it == "LIKED" }.distinctUntilChanged()

        fun notInterested(track: MusicTrack) {
            trackActions.notInterested(track)
            viewModelScope.launch(PerformanceDispatcher.diskIO) { stationEngine.banIfStationSong(track) }
        }

        /** Fork: "Not this" on a radio pick. It leaves Up next or the suggestions, and the radio stops picking it. */
        fun notThisRadioPick(
            track: MusicTrack,
            queueIndex: Int,
        ) {
            val queued = EnhancedMusicPlayerManager.queue.value.getOrNull(queueIndex)
            if (queued?.videoId == track.videoId) EnhancedMusicPlayerManager.removeFromQueue(queueIndex)
            EnhancedMusicPlayerManager.removeAutomixItem(track.videoId)
            viewModelScope.launch(PerformanceDispatcher.diskIO) {
                musicBrain.restRadioPick(track)
                stationEngine.banIfStationSong(track)
            }
        }

        fun dontRecommendArtist(track: MusicTrack) = trackActions.dontRecommendArtist(track)

        fun playNext(track: MusicTrack) = trackActions.playNext(track)

        fun addToQueue(track: MusicTrack) = trackActions.addToQueue(track)

        /** Fork: a radio song plays its other copy, the SoundCloud or Bandcamp song radio found or the copy it replaced. */
        fun playOtherRadioCopy(track: MusicTrack): Boolean = RadioCopySwitch.switch(track.videoId)

        fun playNext(tracks: List<MusicTrack>) = trackActions.playNext(tracks)

        fun addToQueue(tracks: List<MusicTrack>) = trackActions.addToQueue(tracks)

        fun downloadTrack(track: MusicTrack? = null) = trackActions.downloadTrack(track)

        fun removeDownload(track: MusicTrack? = null) = trackActions.removeDownloadTrack(track)

        fun downloadTracks(tracks: List<MusicTrack>) = trackActions.downloadTracks(tracks)

        fun ensureLyricsLoaded(track: MusicTrack) = lyrics.ensureLoaded(track)

        fun warmLyrics(track: MusicTrack) = lyrics.warm(track)

        fun setPlayerOpen(open: Boolean) = lyrics.setPlayerOpen(open)

        fun refreshLyrics() = lyrics.refresh()

        fun browseLyricsCandidates() = lyrics.browseCandidates()

        fun cancelLyricsBrowse() = lyrics.cancelBrowse()

        fun applyLyricsCandidate(candidate: LyricsCandidate) = lyrics.applyCandidate(candidate)

        fun applyEditedLyrics(text: String) = lyrics.applyEdited(text)

        fun adjustLyricsSyncOffset(deltaMs: Long) = lyrics.adjustSyncOffset(deltaMs)

        fun resetLyricsSyncOffset() = lyrics.resetSyncOffset()

        fun setLyricsTextAlign(align: String) = lyrics.setTextAlign(align)

        fun setLyricsShowTranslation(show: Boolean) = lyrics.setShowTranslation(show)

        fun setLyricsShowRomanization(show: Boolean) = lyrics.setShowRomanization(show)

        fun setLyricsAutoRomanize(enabled: Boolean) = lyrics.setAutoRomanize(enabled)

        fun setLyricsRomanizationOnly(enabled: Boolean) = lyrics.setRomanizationOnly(enabled)

        fun setLyricsKeepScreenOn(enabled: Boolean) = lyrics.setKeepScreenOn(enabled)

        fun setLyricsBlurOtherLines(enabled: Boolean) = lyrics.setBlurOtherLines(enabled)

        fun setLyricsAnimationStyle(style: LyricsAnimationStyle) = lyrics.setAnimationStyle(style)

        fun setLyricsGlow(glow: LyricsGlow) = lyrics.setGlow(glow)

        fun setLyricsBackground(style: LyricsBackgroundStyle) = lyrics.setBackground(style)

        override fun onCleared() {
            super.onCleared()
        }
    }
