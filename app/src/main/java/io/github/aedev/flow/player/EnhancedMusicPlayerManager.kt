package io.github.aedev.flow.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.AudioSettingsPersistence
import io.github.aedev.flow.data.local.QueuePersistence
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.innertube.models.MusicQueueFilter
import io.github.aedev.flow.player.error.PlayerDiagnostics
import io.github.aedev.flow.player.musicvideo.MusicVideoItems
import io.github.aedev.flow.player.musicvideo.MusicVideoPlanner
import io.github.aedev.flow.player.queue.QueueShadowDrift
import io.github.aedev.flow.player.queue.QueueShadowTracker
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioLean
import io.github.aedev.flow.player.radio.RadioLeanKind
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import io.github.aedev.flow.service.Media3MusicService
import io.github.aedev.flow.utils.MusicPlayerUtils
import io.github.aedev.flow.utils.UltraTrace
import io.github.aedev.flow.utils.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.pow

@OptIn(UnstableApi::class)
object EnhancedMusicPlayerManager {
    var player: Player? = null
        private set

    /**
     * Genre/mood of the surface the current queue was started from, or null for
     * unscoped queues. Stamped into listen signals by the music service so the
     * brain learns time-of-day × genre context.
     */
    @Volatile
    var playContextGenre: String? = null

    /**
     * Video id of a radio the user asked for by name. The seed is usually already in the playing
     * queue, which the service reads as the same session, so the request has to travel as its own
     * signal. Consumed by the service on the next queue context change.
     */
    @Volatile
    var pendingRadioSeedId: String? = null

    /** Playlist/album radio asked for by name, so the service can seed `RDAMPL` instead of a song. */
    @Volatile
    var pendingRadioPlaylistId: String? = null

    /**
     * Video id of the first song of a station started from the station sheet. It travels with
     * [pendingRadioSeedId], so the service claims that queue for the station instead of seeding
     * YouTube's radio.
     */
    @Volatile
    var pendingStationSeedId: String? = null

    private val _radioLoading = MutableStateFlow(false)

    /** True while the service is seeding or topping up the station, for the queue sheet's spinner. */
    val radioLoading: StateFlow<Boolean> = _radioLoading.asStateFlow()

    fun setRadioLoading(loading: Boolean) {
        _radioLoading.value = loading
    }

    private val _radioFilters = MutableStateFlow<List<MusicQueueFilter>>(emptyList())

    /** Tune chips YouTube served for the active station; empty when the station has none. */
    val radioFilters: StateFlow<List<MusicQueueFilter>> = _radioFilters.asStateFlow()

    fun setRadioFilters(filters: List<MusicQueueFilter>) {
        _radioFilters.value = filters
    }

    /** Asks the service to regenerate the station's autoplay pool with one server-issued chip. */
    fun applyRadioFilter(filter: MusicQueueFilter) {
        _radioFilters.value =
            _radioFilters.value.map { it.copy(selected = it.playlistId == filter.playlistId) }
        val controller = player as? MediaController ?: return
        controller.sendCustomCommand(
            SessionCommand(Media3MusicService.ACTION_APPLY_RADIO_FILTER, Bundle.EMPTY),
            Bundle().apply {
                putString(Media3MusicService.EXTRA_RADIO_FILTER_PLAYLIST_ID, filter.playlistId)
                putString(Media3MusicService.EXTRA_RADIO_FILTER_PARAMS, filter.params)
                putString(Media3MusicService.EXTRA_RADIO_FILTER_TITLE, filter.title)
            },
        )
    }

    private val _radioStationActive = MutableStateFlow(false)

    /** A radio the user started by name: it outruns the endless-radio setting, for this session only. */
    val radioStationActive: StateFlow<Boolean> = _radioStationActive.asStateFlow()

    fun setRadioStationActive(active: Boolean) {
        _radioStationActive.value = active
    }

    private var appContext: Context? = null

    private val _playerInstance = MutableStateFlow<Player?>(null)
    val playerInstance: StateFlow<Player?> = _playerInstance.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var isInitialized = false
    private val exceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("EnhancedMusicPlayer", "Error in player scope: ${throwable.message}", throwable)
        }
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob() + exceptionHandler)

    private var retryCount = 0
    private const val MAX_RETRIES = 3
    private const val STOP_COMMAND_TIMEOUT_MS = 1_500L
    private var positionUpdateJob: kotlinx.coroutines.Job? = null

    // Persistence
    private var queuePersistence: QueuePersistence? = null

    /** The restored track and where it stopped, used once by the next play of that same track. */
    private var resumePosition: Pair<String, Long>? = null

    /** The queue entry a skip has chosen while the player has not moved there yet. */
    private data class PendingSkip(
        val index: Int,
        val mediaId: String,
    )

    private var pendingSkip: PendingSkip? = null
    private var skipJob: kotlinx.coroutines.Job? = null
    private var heldSkipLimit: kotlinx.coroutines.Job? = null
    private var queueHold: kotlinx.coroutines.Job? = null

    /** Reads what a skip has to respect from storage. The app's ViewModel sets it; until then a skip rebuilds. */
    private var readSkipStored: (suspend (MusicTrack) -> MusicSkipPolicy.Stored)? = null

    internal fun setSkipStoredReader(reader: suspend (MusicTrack) -> MusicSkipPolicy.Stored) {
        readSkipStored = reader
    }

    /** The download files the player's items were built from, so a skip can tell when one has changed. */
    private var playerItemFiles: Map<String, Uri> = emptyMap()

    /** A song started before the controller connected, such as a link opening the app; sent on connect. */
    private var playBeforeConnect: (() -> Unit)? = null

    /** Flow Ultra: from a play request to the first moment audio plays (docs/ultra/benchmarks.md). */
    private var toAudio: UltraTrace.Span? = null
    private var keepToAudio = false

    /** Counts started queues, so a saved queue read meanwhile knows a newer one replaced it. */
    private var queueStarts = 0
    private var audioSettingsPersistence: AudioSettingsPersistence? = null

    // Audio Settings State
    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _playbackPitch = MutableStateFlow(0.0f)
    val playbackPitch: StateFlow<Float> = _playbackPitch.asStateFlow()

    // Player state flows
    private val _playerState = MutableStateFlow(MusicPlayerState())
    val playerState: StateFlow<MusicPlayerState> = _playerState.asStateFlow()

    private val abLoopRunner =
        MusicAbLoop(
            positionMs = { player?.takeIf { PlaybackTarget.current == null && it.mediaItemCount > 0 }?.currentPosition },
            currentId = { _currentTrack.value?.videoId },
            send = { loop -> (player as? MediaController)?.let { Media3MusicService.setAbLoop(it, loop) } },
        )

    /** The playing song's A-B loop, if one is set; see [advanceAbLoop]. */
    val abLoop: StateFlow<AbLoop?> get() = abLoopRunner.state

    /** One tap of the A-B button: the first sets A, the second B, the third stops the loop. */
    fun advanceAbLoop() = abLoopRunner.advance()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    /**
     * Number of consumers that need sub-second progress — in practice only the expanded music
     * sheet's seek bar. Everything else (mini player, notification, saved position, elapsed-time
     * label) renders whole seconds, so [playerState] stays on a 1 Hz cadence regardless.
     *
     * Only ever touched from the main thread: the position loop runs on [scope] (Main) and the
     * callers are Compose effects.
     */
    private var preciseProgressConsumers = 0

    private val _preciseProgressWanted = MutableStateFlow(false)

    /** Whether a screen shows the position to the second now, so a cast renderer is asked about it each second. */
    val preciseProgressWanted: StateFlow<Boolean> = _preciseProgressWanted.asStateFlow()

    fun acquirePreciseProgress() {
        preciseProgressConsumers++
        _preciseProgressWanted.value = true
    }

    fun releasePreciseProgress() {
        preciseProgressConsumers = (preciseProgressConsumers - 1).coerceAtLeast(0)
        _preciseProgressWanted.value = preciseProgressConsumers > 0
    }

    // Events
    sealed class PlayerEvent {
        data class RequestPlayTrack(
            val track: MusicTrack,
        ) : PlayerEvent()

        object RequestToggleLike : PlayerEvent()

        /** A skip the player made itself, which needs nothing loaded but still leaves a history row. */
        data class SkippedOnPlayer(
            val track: MusicTrack,
        ) : PlayerEvent()
    }

    private val _playerEvents = MutableSharedFlow<PlayerEvent>()
    val playerEvents: SharedFlow<PlayerEvent> = _playerEvents.asSharedFlow()

    private val _playbackWarnings = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val playbackWarnings: SharedFlow<String> = _playbackWarnings.asSharedFlow()

    /**
     * A swap that keeps the playing song but is a new queue all the same (a saved queue loaded
     * around it). The service would read it as an edit, since the song was already queued, so it is
     * told: the station ends and the radio reseeds. Not replayed, so a service that is not running
     * never acts on a stale swap.
     */
    private val _newQueueAroundCurrent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val newQueueAroundCurrent: SharedFlow<Unit> = _newQueueAroundCurrent.asSharedFlow()

    private val _radioLeans = MutableSharedFlow<RadioLean>(extraBufferCapacity = 4)

    /** Fork: songs the listener queued or played again themself, which radio's next picks lean toward. */
    val radioLeans: SharedFlow<RadioLean> = _radioLeans.asSharedFlow()

    /** Fork: the listener chose [track] themself, as [kind] says; radio follows it with a few songs like it. */
    fun leanRadio(
        track: MusicTrack,
        kind: RadioLeanKind,
    ) {
        _radioLeans.tryEmit(RadioLean(track, kind))
    }

    /** Emitted after every seek, however it was asked for, so other devices hear the new position at once. */
    private val _seekEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val seekEvent: SharedFlow<Unit> = _seekEvent.asSharedFlow()

    // Queue

    private val _queue = MutableStateFlow<List<MusicTrack>>(emptyList())
    val queue: StateFlow<List<MusicTrack>> = _queue.asStateFlow()

    private val queueShadowTracker =
        QueueShadowTracker { drift ->
            Log.w(
                "EnhancedMusicPlayer",
                "Queue shadow drift [${drift.operation}]: ${drift.classification ?: drift.detail}",
            )
        }

    /** Shadow-mode queue drift observations (ULTRA-024 Q1); telemetry only, never changes playback. */
    val queueShadowDrifts: List<QueueShadowDrift> get() = queueShadowTracker.drifts

    internal fun clearQueueShadowDrifts() = queueShadowTracker.clearDrifts()

    private val _automixItems = MutableStateFlow<List<MusicTrack>>(emptyList())
    val automixItems: StateFlow<List<MusicTrack>> = _automixItems.asStateFlow()

    private val _radioReasons = MutableStateFlow<Map<String, RadioWhy>>(emptyMap())

    /** Why each radio song in the pool or the queue is there, by video id: the queue's "why is this playing" line. */
    val radioReasons: StateFlow<Map<String, RadioWhy>> = _radioReasons.asStateFlow()

    private val radioOccurrences = RadioReasonOccurrences()

    private fun syncRadioReasons() {
        _radioReasons.value = radioOccurrences.projection()
    }

    /** Adds [reasons]; songs that left both the queue and the pool lose theirs. */
    fun addRadioReasons(reasons: Map<String, RadioWhy>) {
        for ((videoId, why) in reasons) {
            radioOccurrences.assignReason(videoId, why)
        }
        syncRadioReasons()
    }

    internal fun radioCopyOccurrence(videoId: String) = radioOccurrences.copyOccurrence(videoId, currentQueueIndex.value)

    internal fun replaceRadioCopy(
        occurrenceId: Long,
        oldVideoId: String,
        track: MusicTrack,
        why: RadioWhy,
        rememberLane: RadioLane?,
    ): Boolean {
        val queueIndex = radioOccurrences.queueIndexOf(occurrenceId)
        if (queueIndex >= 0) {
            if (_queue.value.getOrNull(queueIndex)?.videoId != oldVideoId) return false
            if (!replaceQueueTrack(queueIndex, oldVideoId, track, showsVideo = false)) return false
        } else {
            val poolIndex = radioOccurrences.poolIndexOf(occurrenceId)
            if (poolIndex < 0) return false
            if (_automixItems.value.getOrNull(poolIndex)?.videoId != oldVideoId) return false
            if (!radioOccurrences.replacePoolTrackAt(poolIndex, track)) return false
            _automixItems.value = radioOccurrences.poolTracks()
            syncRadioReasons()
        }
        radioOccurrences.setReason(occurrenceId, why)
        radioOccurrences.setRememberedLane(occurrenceId, rememberLane)
        syncRadioReasons()
        triggerQueueSave()
        return true
    }

    /** The queue's copy-switch state as the store keeps it: only picks with another copy to switch to. */
    private fun savedRadioCopies(): Map<String, QueuePersistence.SavedRadioCopy> =
        radioOccurrences
            .projection()
            .mapNotNull { (id, why) ->
                why.original?.let { original ->
                    id to QueuePersistence.SavedRadioCopy(original, why.playedFrom?.name, why.lane.name, why.signal.name)
                }
            }.toMap()

    /** The reasons [copies] come back as on a restored queue; duplicate video ids are ambiguous and dropped. */
    private fun restoredRadioReasons(copies: Map<String, QueuePersistence.SavedRadioCopy>): Map<String, RadioWhy> {
        if (copies.isEmpty()) return emptyMap()
        return copies
            .mapNotNull { (id, saved) ->
                if (radioOccurrences.videoIdOccurrenceCount(id) != 1) return@mapNotNull null
                val original = saved.original ?: return@mapNotNull null
                val playedFrom = saved.playedFrom?.let(::radioLaneNamed)
                val why =
                    RadioWhy(
                        lane = saved.lane?.let(::radioLaneNamed) ?: playedFrom ?: RadioLane.YOUTUBE_MUSIC,
                        signal = saved.signal?.let(::radioSignalNamed) ?: RadioSignal.RADIO,
                        playedFrom = playedFrom,
                        original = original,
                    )
                id to why
            }.toMap()
    }

    private fun radioLaneNamed(name: String): RadioLane? = RadioLane.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun radioSignalNamed(name: String): RadioSignal? = RadioSignal.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private val _currentQueueIndex = MutableStateFlow(0)
    val currentQueueIndex: StateFlow<Int> = _currentQueueIndex.asStateFlow()

    private val _currentTrack = MutableStateFlow<MusicTrack?>(null)
    val currentTrack: StateFlow<MusicTrack?> = _currentTrack.asStateFlow()

    private val _isRestoredQueue = MutableStateFlow(false)

    /** True while the queue is the one brought back from last time and nothing has played since. */
    val isRestoredQueue: StateFlow<Boolean> = _isRestoredQueue.asStateFlow()

    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    private val _playingFrom = MutableStateFlow("Flow Music")
    val playingFrom: StateFlow<String> = _playingFrom.asStateFlow()

    private val _isLiked = MutableStateFlow(false)
    val isLiked: StateFlow<Boolean> = _isLiked.asStateFlow()

    private var pendingPlayNextMediaId: String? = null
    private var pendingPlayNextMediaIndex: Int = MusicQueuePlanner.INDEX_UNSET

    // OPTIMIZED: Pre-fetch next track to reduce gap
    private fun prefetchNextTrack() {
        val queue = _queue.value
        val idx = currentPlaybackQueueIndex()

        if (idx != -1 && idx < queue.size - 1) {
            val nextTrack = queue[idx + 1]
            if (!MusicIds.isOffYouTube(nextTrack.videoId) && MusicPlayerUtils.cachedPlayback(nextTrack.videoId) == null) {
                scope.launch(Dispatchers.IO) {
                    try {
                        if (isDownloaded(nextTrack.videoId)) return@launch
                        resolveStreamUrl(nextTrack.videoId)
                        Log.d("EnhancedMusicPlayer", "Pre-fetched URL for next track: ${nextTrack.title}")
                    } catch (e: Exception) {
                        Log.e("EnhancedMusicPlayer", "Failed to pre-fetch next track", e)
                    }
                }
            }
        }
    }

    suspend fun resolveStreamUrl(videoId: String): String? =
        try {
            MusicPlayerUtils.playerResponseForPlayback(videoId).getOrNull()?.streamUrl
        } catch (e: Exception) {
            Log.e("EnhancedMusicPlayer", "Error resolving URL for $videoId", e)
            null
        }

    /** Whether a song plays from its download, whose stream then needs no warming. */
    private var isDownloaded: suspend (videoId: String) -> Boolean = { false }

    fun initialize(
        context: Context,
        isDownloaded: suspend (videoId: String) -> Boolean,
    ) {
        if (isInitialized) return
        this.isDownloaded = isDownloaded
        appContext = context.applicationContext
        isInitialized = true

        queuePersistence = QueuePersistence.getInstance(context)
        audioSettingsPersistence = AudioSettingsPersistence.getInstance(context)

        connectController(context)
        startPositionUpdates()
    }

    /**
     * Builds the controller for the music service. False when Android reports the service missing,
     * which happens when the component is disabled on the device (a blocker app, some ROMs): Media3
     * then throws from the token, and that has to cost music playback, not the app (#1439).
     */
    private fun connectController(context: Context): Boolean {
        val sessionToken =
            try {
                SessionToken(context, ComponentName(context, Media3MusicService::class.java))
            } catch (e: IllegalArgumentException) {
                PlayerDiagnostics.logError("EnhancedMusicPlayer", "music service unavailable: ${e.message}", e)
                return false
            }
        controllerFuture =
            MediaController
                .Builder(context, sessionToken)
                .setConnectionHints(bundleOf(APP_CONTROLLER_HINT to true))
                .buildAsync()

        controllerFuture?.addListener({
            try {
                val controller = controllerFuture?.get()
                player = controller
                _playerInstance.value = controller
                if (controller != null) {
                    setupPlayerListener(controller)

                    val startedBeforeConnect = playBeforeConnect
                    playBeforeConnect = null
                    scope.launch {
                        if (startedBeforeConnect != null) {
                            Log.d("EnhancedMusicPlayer", "Starting the song asked for before the controller connected")
                            startedBeforeConnect()
                        } else {
                            restoreSavedQueue()
                        }
                        restoreAudioSettings()
                    }
                }
            } catch (e: ExecutionException) {
                e.printStackTrace()
            } catch (e: InterruptedException) {
                e.printStackTrace()
            }
        }, MoreExecutors.directExecutor())
        return true
    }

    private fun setupPlayerListener(controller: Player) {
        // The service owns repeat and shuffle; the buttons show what the player will actually do.
        _repeatMode.value = RepeatMode.fromPlayer(controller.repeatMode)
        _shuffleEnabled.value = controller.shuffleModeEnabled
        controller.addListener(
            object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    if (reason == Player.DISCONTINUITY_REASON_SEEK) _seekEvent.tryEmit(Unit)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    updatePlayerState()
                    if (playbackState == Player.STATE_ENDED) {
                    }
                }

                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    updatePlayerState()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    updatePlayerState()
                    if (isPlaying) {
                        toAudio?.end()
                        toAudio = null
                        UltraTrace.heard()
                        _isRestoredQueue.value = false
                        startPositionUpdates()
                    } else if (!controller.playWhenReady && controller.mediaItemCount > 0) {
                        // A real pause, not a buffer: the spot is saved now, so a closed app comes back to it.
                        _currentPosition.value = controller.currentPosition
                        saveQueueNow()
                    }
                }

                override fun onMediaItemTransition(
                    mediaItem: MediaItem?,
                    reason: Int,
                ) {
                    if (mediaItem == null) return
                    pendingSkip?.let { skip ->
                        if (mediaItem.mediaId != skip.mediaId) return
                        pendingSkip = null
                        heldSkipLimit?.cancel()
                    }

                    val isAutomaticTransition = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                    if (enforcePendingPlayNext(controller, mediaItem, isAutomaticTransition)) {
                        return
                    }

                    syncCurrentTrackFromMediaItem(controller, mediaItem)
                    abLoopRunner.songChanged(_currentTrack.value?.videoId)
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                        // Fork: a new song shows its own length, never the last song's while the player reads it.
                        _playerState.value = _playerState.value.copy(duration = knownDurationMs(controller))
                    }
                    if (
                        isAutomaticTransition ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                    ) {
                        _currentPosition.value = 0L
                        _playerState.value = _playerState.value.copy(position = 0L)
                    } else {
                        _currentPosition.value = controller.currentPosition
                    }
                    // Fork: a song change is saved at once, so an app closed right after it comes back to this song.
                    lastPlayingSaveAt = SystemClock.elapsedRealtime()
                    saveQueueNow()
                    prefetchNextTrack()
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    _repeatMode.value = RepeatMode.fromPlayer(repeatMode)
                }

                // Every shuffle, from the app, the card, a headset or the car, lands here.
                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                    val turnedOn = shuffleModeEnabled && !_shuffleEnabled.value
                    _shuffleEnabled.value = shuffleModeEnabled
                    if (turnedOn) shuffleQueue() else triggerQueueSave()
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Log.e("EnhancedMusicPlayer", "Player error: ${error.errorCodeName} (${error.errorCode})", error)
                    retryCount = 0
                }
            },
        )
    }

    /** The playing song's length as far as it is known: the player's, else its listing's, else 0. */
    private fun knownDurationMs(controller: Player): Long =
        controller.duration.takeIf { it > 0 } ?: ((_currentTrack.value?.duration ?: 0) * 1000L)

    private fun syncCurrentTrackFromMediaItem(
        controller: Player,
        mediaItem: MediaItem,
    ) {
        val trackId = mediaItem.mediaId
        val currentQ = _queue.value
        val queueIndex =
            MusicQueuePlanner.currentQueueIndex(
                queueIds = currentQ.map { it.videoId },
                playerIndex = controller.currentMediaItemIndex,
                currentTrackId = trackId,
            )
        val track = currentQ.getOrNull(queueIndex) ?: currentQ.find { it.videoId == trackId }
        if (track != null) {
            val resolvedIndex =
                if (queueIndex != MusicQueuePlanner.INDEX_UNSET) {
                    queueIndex
                } else {
                    currentQ.indexOf(track)
                }
            _currentTrack.value = track
            _currentQueueIndex.value = resolvedIndex.coerceAtLeast(0)
        } else {
            adoptPlayerQueue(controller)
        }
        if (
            pendingPlayNextMediaId == trackId &&
            (
                pendingPlayNextMediaIndex == MusicQueuePlanner.INDEX_UNSET ||
                    pendingPlayNextMediaIndex == controller.currentMediaItemIndex
            )
        ) {
            clearPendingPlayNext()
        }
    }

    /**
     * The app sets its queue before it hands the player any item, so an item it does not know was
     * loaded by someone else, such as the car (#1221). The player's items become the queue, so the
     * app shows, saves and extends what is actually playing.
     */
    private fun adoptPlayerQueue(controller: Player) {
        val adopted = adoptedQueue((0 until controller.mediaItemCount).map(controller::getMediaItemAt))
        if (adopted.isEmpty()) return
        val index = controller.currentMediaItemIndex.coerceIn(0, adopted.lastIndex)
        Log.d("EnhancedMusicPlayer", "Adopting a queue of ${adopted.size} the app did not set")
        playerItemFiles = emptyMap()
        _queue.value = adopted
        radioOccurrences.replaceQueue(adopted, preserve = false)
        syncRadioReasons()
        queueShadowTracker.replaceAll(adopted, "adoptPlayerQueue")
        _currentQueueIndex.value = index
        _currentTrack.value = adopted[index]
        triggerQueueSave()
    }

    private fun enforcePendingPlayNext(
        controller: Player,
        mediaItem: MediaItem,
        isAutomaticTransition: Boolean,
    ): Boolean {
        val expectedMediaId = pendingPlayNextMediaId
        val actualMediaId = mediaItem.mediaId
        if (!MusicQueuePlanner.shouldForcePendingPlayNext(
                isAutomaticTransition = isAutomaticTransition,
                pendingMediaId = expectedMediaId,
                pendingPlayerIndex = pendingPlayNextMediaIndex,
                actualMediaId = actualMediaId,
                actualPlayerIndex = controller.currentMediaItemIndex,
            )
        ) {
            return false
        }

        val targetIndex =
            findPlayerMediaItemIndex(
                controller = controller,
                mediaId = expectedMediaId ?: return false,
                preferredIndex = pendingPlayNextMediaIndex,
            )
        if (targetIndex == MusicQueuePlanner.INDEX_UNSET) {
            Log.w("EnhancedMusicPlayer", "Pending play-next item $expectedMediaId is missing from player queue")
            clearPendingPlayNext()
            return false
        }

        Log.w(
            "EnhancedMusicPlayer",
            "Auto transition landed on $actualMediaId; forcing queued play-next item $expectedMediaId",
        )
        controller.seekTo(targetIndex, 0L)
        controller.play()
        return true
    }

    private fun findPlayerMediaItemIndex(
        controller: Player,
        mediaId: String,
        preferredIndex: Int = MusicQueuePlanner.INDEX_UNSET,
    ): Int {
        if (
            preferredIndex in 0 until controller.mediaItemCount &&
            controller.getMediaItemAt(preferredIndex).mediaId == mediaId
        ) {
            return preferredIndex
        }

        for (index in 0 until controller.mediaItemCount) {
            if (controller.getMediaItemAt(index).mediaId == mediaId) {
                return index
            }
        }
        return MusicQueuePlanner.INDEX_UNSET
    }

    private fun currentPlaybackQueueIndex(): Int {
        val queue = _queue.value
        return MusicQueuePlanner.currentQueueIndex(
            queueIds = queue.map { it.videoId },
            playerIndex = player?.currentMediaItemIndex ?: MusicQueuePlanner.INDEX_UNSET,
            currentTrackId = _currentTrack.value?.videoId,
        )
    }

    // Queue entries the Song/Video switch set to play with their picture; every rebuild keeps it.
    private val videoIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun showsVideo(videoId: String): Boolean = videoId in videoIds

    /** A device file plays from its MediaStore URI, a SoundCloud or Bandcamp song from its own; everything else resolves through `music://`. */
    private fun streamUri(videoId: String): Uri =
        LocalMediaIds.audioUri(videoId) ?: ExternalMusicIds.streamAddress(videoId)?.toUri()
            ?: MusicVideoItems.streamUri(videoId, showsVideo(videoId))

    /**
     * Puts [track] in place of the queue entry at [index] while that entry is still [expectedId], the playing entry keeping
     * its place within [track]'s length; [keepReason] keeps its radio reason (the Song/Video switch). Main thread only.
     */
    fun replaceQueueTrack(
        index: Int,
        expectedId: String,
        track: MusicTrack,
        showsVideo: Boolean,
        keepReason: Boolean = false,
    ): Boolean {
        val p = player ?: return false
        val queue = _queue.value
        if (queue.getOrNull(index)?.videoId != expectedId) return false
        if (index >= p.mediaItemCount || p.getMediaItemAt(index).mediaId != expectedId) return false

        videoIds -= expectedId
        if (showsVideo) videoIds += track.videoId
        _queue.value = queue.toMutableList().also { it[index] = track }
        radioOccurrences.replaceQueueTrackAt(index, track, keepReason)
        syncRadioReasons()
        queueShadowTracker.replaceTrack(index, track, _queue.value, "replaceQueueTrack")
        val positionMs = p.currentPosition.takeIf { p.currentMediaItemIndex == index }
        p.replaceMediaItem(index, buildMediaItem(track))
        if (positionMs != null) p.seekTo(index, MusicVideoPlanner.positionWithin(positionMs, track.duration))
        triggerQueueSave()
        return true
    }

    private fun buildMediaItem(
        track: MusicTrack,
        uri: Uri = streamUri(track.videoId),
        useCacheKey: Boolean = !MusicIds.isOffYouTube(track.videoId),
    ): MediaItem = musicMediaItem(track, uri, useCacheKey)

    private fun clearPendingPlayNext() {
        pendingPlayNextMediaId = null
        pendingPlayNextMediaIndex = MusicQueuePlanner.INDEX_UNSET
    }

    private fun updatePlayerState() {
        player?.let { p ->
            // A parked or restored song is not loaded yet: the empty player would read it as 0:00.
            if (p.mediaItemCount == 0 && resumePosition != null && resumePosition?.first == _currentTrack.value?.videoId) {
                _playerState.value = _playerState.value.copy(isPlaying = false, isBuffering = false, playWhenReady = false)
                return
            }
            if (p.playbackState == Player.STATE_READY && p.isPlaying) {
                retryCount = 0
            }

            _playerState.value =
                _playerState.value.copy(
                    isPlaying = p.isPlaying,
                    isBuffering = p.playbackState == Player.STATE_BUFFERING,
                    playWhenReady = p.playWhenReady,
                    duration = if (pendingSkip == null && p.duration > 0) p.duration else _playerState.value.duration,
                    position = if (pendingSkip == null) p.currentPosition else 0L,
                )
        }
    }

    private var lastPlayingSaveAt = 0L

    private fun startPositionUpdates() {
        positionUpdateJob?.cancel()
        positionUpdateJob =
            scope.launch {
                while (true) {
                    val p = player
                    if (p != null && p.isPlaying) {
                        // A held skip shows the next song while the player still plays the old one.
                        val position = if (pendingSkip == null) p.currentPosition else 0L
                        _currentPosition.value = position
                        // While playing, the saved spot follows along; pauses and song changes save at once.
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastPlayingSaveAt >= PLAYING_SAVE_INTERVAL_MS) {
                            lastPlayingSaveAt = now
                            triggerQueueSave()
                        }

                        // Coarsened deliberately. Every consumer of playerState renders seconds, but a
                        // copy here emits a whole new MusicPlayerState to the mini player and the
                        // playback service, so it must not follow the fast tick.
                        val state = _playerState.value
                        val duration = if (pendingSkip == null && p.duration > 0) p.duration else state.duration
                        if (position / 1000L != state.position / 1000L || duration != state.duration) {
                            _playerState.value = state.copy(position = position, duration = duration)
                        }

                        kotlinx.coroutines.delay(
                            if (preciseProgressConsumers > 0) {
                                PRECISE_POSITION_INTERVAL_MS
                            } else {
                                COARSE_POSITION_INTERVAL_MS
                            },
                        )
                    } else {
                        // Asleep until something plays: a paused player costs no wake-ups.
                        _playerState.first { it.isPlaying }
                    }
                }
            }
    }

    // --- Playback Control Methods ---

    fun setPendingTrack(
        track: MusicTrack,
        sourceName: String? = null,
    ) {
        clearPendingPlayNext()
        player?.stop()
        player?.clearMediaItems()

        _currentTrack.value = track
        sourceName?.let { _playingFrom.value = it }
        _playerState.value =
            _playerState.value.copy(
                isPlaying = false,
                isBuffering = false,
                isPreparing = true,
                position = 0,
            )
    }

    fun setCurrentTrack(
        track: MusicTrack,
        sourceName: String?,
    ) {
        clearPendingPlayNext()
        _currentTrack.value = track
        sourceName?.let { _playingFrom.value = it }
    }

    fun showPlaybackWarning(message: String) {
        _playbackWarnings.tryEmit(message)
    }

    fun playTrack(
        track: MusicTrack,
        audioUrl: String,
        queue: List<MusicTrack> = emptyList(),
        startIndex: Int = -1,
        startPositionMs: Long = 0,
        sourceName: String? = null,
        localUriOverrides: Map<String, Uri> = emptyMap(),
    ) {
        // A replay after connecting keeps the span its first request opened, so the wait to connect counts.
        if (keepToAudio) {
            keepToAudio = false
        } else {
            toAudio?.end()
            toAudio = UltraTrace.begin(UltraTrace.START_TO_AUDIO)
        }
        dropPendingSkip()
        val context = appContext
        if (player == null && controllerFuture == null && context != null && !connectController(context)) {
            showPlaybackWarning(context.getString(R.string.music_service_disabled))
            return
        }
        queueStarts++
        if (player == null && controllerFuture != null) {
            playBeforeConnect = {
                keepToAudio = true
                playTrack(track, audioUrl, queue, startIndex, startPositionMs, sourceName, localUriOverrides)
            }
        }
        val restoredStart = resumePosition?.takeIf { (id, _) -> id == track.videoId && startPositionMs == 0L }?.second
        resumePosition = null
        val holdFrom = (player as? MediaController)?.takeIf { it.isPlaying && it.currentMediaItem?.mediaId != track.videoId }
        if (holdFrom == null) {
            player?.stop()
            player?.clearMediaItems()
        }
        clearPendingPlayNext()
        // A new queue ends a named station even when it shares tracks with it, which the service
        // would read as the same session. Start radio re-marks it from its pending seed.
        // Fork: the same queue rebuilt around another of its songs (a queue tap, a skip) keeps it.
        if (queue.map { it.videoId } != _queue.value.map { it.videoId }) _radioStationActive.value = false

        _playerState.value = _playerState.value.copy(isPreparing = false)

        val activeQueue = if (queue.isNotEmpty()) queue else listOf(track)
        _queue.value = activeQueue
        radioOccurrences.replaceQueue(activeQueue, preserve = false)
        syncRadioReasons()
        queueShadowTracker.replaceAll(activeQueue, "playTrack")
        _currentTrack.value = track
        // Fork: the new song's own length (0 while unknown), not the one it replaces.
        _playerState.value = _playerState.value.copy(duration = track.duration * 1000L)
        sourceName?.let { _playingFrom.value = it }

        val mediaItems =
            activeQueue.map { t ->
                val localUri = localUriOverrides[t.videoId]
                val uri =
                    localUri
                        ?: if (t.videoId == track.videoId && audioUrl.isNotEmpty() && !showsVideo(t.videoId) &&
                            !MusicIds.isOffYouTube(t.videoId)
                        ) {
                            Uri.parse(audioUrl)
                        } else {
                            streamUri(t.videoId)
                        }

                buildMediaItem(t, uri, useCacheKey = localUri == null && !MusicIds.isOffYouTube(t.videoId))
            }

        val startIdx = if (startIndex >= 0) startIndex else activeQueue.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)

        playerItemFiles = localUriOverrides
        if (holdFrom != null) {
            replaceQueueAfterHold(holdFrom, track, mediaItems, startIdx, restoredStart ?: startPositionMs)
        } else {
            player?.setMediaItems(mediaItems, startIdx, restoredStart ?: startPositionMs)
            player?.prepare()
            player?.play()
        }

        prefetchNextTrack()
    }

    fun updateQueue(newQueue: List<MusicTrack>) {
        if (newQueue.isEmpty()) return

        _queue.value = newQueue
        radioOccurrences.replaceQueue(newQueue, preserve = false)
        syncRadioReasons()
        queueShadowTracker.replaceAll(newQueue, "updateQueue")
        if (pendingPlayNextMediaId != null && newQueue.none { it.videoId == pendingPlayNextMediaId }) {
            clearPendingPlayNext()
        }
        queueEdited()

        scope.launch {
            val currentMediaId = player?.currentMediaItem?.mediaId
            val currentPosition = player?.currentPosition ?: 0L

            val mediaItems = newQueue.map { track -> buildMediaItem(track) }

            val newIndex =
                MusicQueuePlanner
                    .currentQueueIndex(
                        queueIds = newQueue.map { it.videoId },
                        playerIndex = player?.currentMediaItemIndex ?: _currentQueueIndex.value,
                        currentTrackId = currentMediaId,
                    ).coerceAtLeast(0)

            player?.let { p ->
                if (p.mediaItemCount != mediaItems.size || p.currentMediaItem?.mediaId != currentMediaId) {
                    playerItemFiles = emptyMap()
                    p.setMediaItems(mediaItems, newIndex, currentPosition)
                }
            }
        }
    }

    /**
     * Physically rearranges the queue: the playing track is pinned to the top and everything else
     * is randomized. The player's items are put around the playing one, so it never restarts or rebuffers.
     */
    fun shuffleQueue() {
        scope.launch {
            val currentQ = _queue.value
            if (currentQ.size < 2) return@launch
            val currentIdx =
                currentPlaybackQueueIndex().takeIf { it in currentQ.indices }
                    ?: _currentQueueIndex.value.coerceIn(0, currentQ.size - 1)
            val order =
                buildList {
                    add(currentIdx)
                    addAll(currentQ.indices.filter { it != currentIdx }.shuffled())
                }
            val target = order.map { currentQ[it] }
            _queue.value = target
            radioOccurrences.shuffleQueue(order)
            syncRadioReasons()
            queueShadowTracker.shuffled(target, "shuffleQueue", permutation = order)
            clearPendingPlayNext()
            player?.let { p ->
                val playerIds = List(p.mediaItemCount) { p.getMediaItemAt(it).mediaId }
                PlaylistQueueOrder
                    .indexOrder(playerIds, p.currentMediaItemIndex, target.map { it.videoId }, targetIndex = 0)
                    ?.let(p::reorderAround)
            }
            queueEdited()
        }
    }

    fun updateAutomixItems(
        items: List<MusicTrack>,
        artistCap: Int = MusicRadioPlanner.MAX_TRACKS_PER_ARTIST,
    ) {
        val pool =
            MusicRadioPlanner.seedPool(
                candidates = items,
                current = _currentTrack.value,
                queue = _queue.value,
                artistCap = artistCap,
            )
        _automixItems.value = pool
        radioOccurrences.replacePool(pool)
        syncRadioReasons()
        triggerQueueSave()
    }

    /** Radio top-up path: grows the suggestion pool without disturbing what's already in it. */
    fun appendAutomixItems(
        items: List<MusicTrack>,
        artistCap: Int = MusicRadioPlanner.MAX_TRACKS_PER_ARTIST,
    ) {
        if (items.isEmpty()) return
        val existing = _automixItems.value
        val grown =
            MusicRadioPlanner.growPool(
                existing = existing,
                incoming = items,
                current = _currentTrack.value,
                queue = _queue.value,
                artistCap = artistCap,
            )
        if (grown === existing) return
        _automixItems.value = grown
        radioOccurrences.appendPool(grown)
        syncRadioReasons()
        triggerQueueSave()
    }

    /** Fork: puts [track] in place of the pool song [videoId]; false when the pool no longer holds it. */
    fun replaceAutomixItem(
        videoId: String,
        track: MusicTrack,
    ): Boolean {
        val pool = _automixItems.value
        val index = pool.indexOfFirst { it.videoId == videoId }
        if (index < 0) return false
        _automixItems.value = pool.toMutableList().also { it[index] = track }
        radioOccurrences.replacePoolTrackAt(index, track)
        syncRadioReasons()
        triggerQueueSave()
        return true
    }

    /** Fork: puts [items] at the head of the radio pool, ahead of its other songs; one already in the pool moves up. */
    fun leadAutomixItems(items: List<MusicTrack>) {
        leadAutomixItems(items, emptyList())
    }

    internal fun leadAutomixItems(
        items: List<MusicTrack>,
        detached: List<RemovedQueueTrack>,
    ) {
        if (items.isEmpty()) return
        val oldPool = _automixItems.value
        val keys = items.mapTo(HashSet(), MusicRadioPlanner::keyOf)
        val keptOld = oldPool.filterNot { MusicRadioPlanner.keyOf(it) in keys }
        val pool = items + keptOld
        _automixItems.value = pool
        radioOccurrences.leadPool(items, keptOld, detached.mapNotNull { it.radioSlot })
        syncRadioReasons()
        triggerQueueSave()
    }

    fun removeAutomixItem(videoId: String) {
        val updated = _automixItems.value.filterNot { it.videoId == videoId }
        if (updated.size != _automixItems.value.size) {
            _automixItems.value = updated
            radioOccurrences.removePoolByVideoId(videoId)
            syncRadioReasons()
            triggerQueueSave()
        }
    }

    private fun radioMatchKey(slot: RadioReasonSlot): String? =
        slot.radioSourceId ?: slot.track.videoId.takeIf { slot.radioOwned || slot.why != null }

    private fun selectRadioQueueIndices(
        radioIds: List<String>,
        afterIndex: Int,
    ): List<Int> {
        if (radioIds.isEmpty()) return emptyList()
        val remaining = radioIds.groupingBy { it }.eachCount().toMutableMap()
        val slots = radioOccurrences.queueSlots()
        val candidates = (afterIndex + 1).coerceAtLeast(0) until slots.size
        val chosen = ArrayList<Int>()
        for (index in candidates) {
            val key = radioMatchKey(slots[index]) ?: continue
            val left = remaining[key] ?: 0
            if (left > 0) {
                chosen += index
                remaining[key] = left - 1
            }
        }
        return chosen.sorted()
    }

    private fun leftoverRadioIds(
        radioIds: List<String>,
        consumedKeys: List<String>,
    ): List<String> {
        val consumed = consumedKeys.groupingBy { it }.eachCount().toMutableMap()
        val leftover = ArrayList<String>(radioIds.size)
        for (id in radioIds) {
            val count = consumed[id] ?: 0
            if (count > 0) consumed[id] = count - 1 else leftover += id
        }
        return leftover
    }

    internal fun removeQueuedRadioPicks(
        radioIds: List<String>,
        afterIndex: Int,
    ): List<String> {
        val slots = radioOccurrences.queueSlots()
        val chosen = selectRadioQueueIndices(radioIds, afterIndex)
        val chosenKeys = chosen.map { radioMatchKey(slots[it]) ?: slots[it].track.videoId }
        chosen.asReversed().forEach { removeFromQueue(it) }
        return leftoverRadioIds(radioIds, chosenKeys)
    }

    internal fun detachQueuedRadioPicks(
        radioIds: List<String>,
        afterIndex: Int,
    ): Pair<List<String>, List<RemovedQueueTrack>> {
        val slots = radioOccurrences.queueSlots()
        val chosen = selectRadioQueueIndices(radioIds, afterIndex)
        val chosenKeys = chosen.map { radioMatchKey(slots[it]) ?: slots[it].track.videoId }
        val detached = ArrayList<RemovedQueueTrack>()
        chosen.asReversed().forEach { index ->
            removeFromQueue(index)?.let(detached::add)
        }
        return leftoverRadioIds(radioIds, chosenKeys) to detached.asReversed()
    }

    /** Saves an edited queue, and hands it to the device the user drives from here, if any. */
    private fun queueEdited() {
        triggerQueueSave()
        PlaybackTarget.current?.setQueue(_queue.value.map { it.videoId })
    }

    private fun triggerQueueSave() {
        val currentQ = _queue.value
        if (currentQ.isNotEmpty()) {
            queuePersistence?.saveQueueDebounced(
                queue = currentQ,
                currentIndex = _currentQueueIndex.value,
                currentPosition = _currentPosition.value, // Use StateFlow for thread safety
                currentTrackId = _currentTrack.value?.videoId,
                shuffleEnabled = _shuffleEnabled.value,
                repeatMode = _repeatMode.value.savedCode,
                automix = _automixItems.value,
                radioCopies = savedRadioCopies(),
            )
        }
    }

    /**
     * Restore queue from persistent storage
     */
    private suspend fun restoreSavedQueue() {
        try {
            val starts = queueStarts
            val restored = queuePersistence?.restoreQueue()?.let(::restoredMusicQueue) ?: return
            if (queueStarts != starts) {
                Log.d("EnhancedMusicPlayer", "Saved queue skipped: a newer queue started while it was read")
                return
            }
            val controller = player
            val loadedItem = controller?.currentMediaItem
            // The system media controls may already have resumed this queue in the service.
            val resumedBySystem = loadedItem != null && restored.queue.any { it.videoId == loadedItem.mediaId }
            if (loadedItem != null && !resumedBySystem) return

            Log.d("EnhancedMusicPlayer", "Restoring saved queue: ${restored.queue.size} tracks")
            _isRestoredQueue.value = controller?.isPlaying != true

            // The service may have rearranged a resumed queue (a shuffle while the app was closed).
            val playerOrder = controller?.let { c -> List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId } }
            val restoredQueue =
                playerOrder
                    ?.takeIf { resumedBySystem }
                    ?.let { order -> PlaylistQueueOrder.alignTo(restored.queue, order) { it.videoId } }
                    ?: restored.queue
            _queue.value = restoredQueue
            radioOccurrences.replaceQueue(restoredQueue, preserve = false)
            queueShadowTracker.replaceAll(restoredQueue, "restoreSavedQueue")
            _currentQueueIndex.value = restored.index
            // A pool saved by an older build can repeat an upload, which the queue list cannot draw.
            val restoredPool = MusicRadioPlanner.cleanPool(restored.automix)
            _automixItems.value = restoredPool
            radioOccurrences.replacePool(restoredPool)
            syncRadioReasons()
            restoredRadioReasons(restored.radioCopies).takeIf { it.isNotEmpty() }?.let { addRadioReasons(it) }
            // A queue the service resumed already carries its shuffle; otherwise it comes back with it.
            if (!resumedBySystem) applySavedShuffle(controller, restored.shuffleEnabled)

            if (controller != null && loadedItem != null) {
                syncCurrentTrackFromMediaItem(controller, loadedItem)
                // Already playing when this controller connected, so no change callback reports it.
                updatePlayerState()
                if (controller.isPlaying) startPositionUpdates()
                return
            }
            restored.track?.let {
                _currentTrack.value = it
                _currentPosition.value = restored.resumePositionMs
                resumePosition = it.videoId to restored.resumePositionMs
                val state = _playerState.value
                _playerState.value =
                    state.copy(
                        position = restored.resumePositionMs,
                        duration = if (it.duration > 0) it.duration * 1000L else state.duration,
                    )
            }
        } catch (e: Exception) {
            Log.e("EnhancedMusicPlayer", "Failed to restore queue", e)
        }
    }

    /**
     * Force save current queue immediately.
     * Uses cached position from StateFlow for thread safety.
     */
    fun saveQueueNow() {
        scope.launch(Dispatchers.IO) { persistQueueNow() }
    }

    /** [saveQueueNow], awaited: a profile switch saves the queue before the player stops and clears it. */
    suspend fun persistQueueNow() {
        queuePersistence?.cancelPendingSave()
        val currentQ = _queue.value
        if (currentQ.isNotEmpty()) {
            queuePersistence?.saveQueueImmediate(
                queue = currentQ,
                currentIndex = _currentQueueIndex.value,
                currentPosition = _currentPosition.value, // Use StateFlow for thread safety
                currentTrackId = _currentTrack.value?.videoId,
                shuffleEnabled = _shuffleEnabled.value,
                repeatMode = _repeatMode.value.savedCode,
                automix = _automixItems.value,
                radioCopies = savedRadioCopies(),
            )
        }
    }

    fun togglePlayPause() {
        PlaybackTarget.current?.let { remote ->
            remote.command(if (remote.playing) "pause" else "play")
            return
        }
        scope.launch {
            player?.let { p ->
                if (p.mediaItemCount == 0 && _currentTrack.value != null) {
                    _currentTrack.value?.let { track ->
                        _playerEvents.emit(PlayerEvent.RequestPlayTrack(track))
                    }
                } else if (Util.shouldShowPlayButton(p)) {
                    // Not isPlaying: while the next song buffers under a skip fade, the old song is still heard.
                    p.play()
                } else {
                    p.pause()
                }
            }
        }
    }

    private fun insertQueueTrackForPlayNext(
        track: MusicTrack,
        carried: RadioReasonSlot?,
        radioOwned: Boolean,
    ) {
        val currentQ = _queue.value.toMutableList()
        val insertIdx =
            MusicQueuePlanner.playNextInsertionIndex(
                queueIds = currentQ.map { it.videoId },
                playerIndex = player?.currentMediaItemIndex ?: MusicQueuePlanner.INDEX_UNSET,
                currentTrackId = _currentTrack.value?.videoId,
            )

        currentQ.add(insertIdx, track)
        _queue.value = currentQ
        radioOccurrences.queueAdd(insertIdx, track, carried, radioOwned)
        syncRadioReasons()
        queueShadowTracker.insert(insertIdx, track, currentQ, "playNext")
        pendingPlayNextMediaId = track.videoId
        pendingPlayNextMediaIndex = insertIdx

        player?.let { p ->
            val playerInsertIdx =
                when {
                    p.currentMediaItemIndex in 0 until p.mediaItemCount -> p.currentMediaItemIndex + 1
                    else -> insertIdx
                }.coerceIn(0, p.mediaItemCount)

            if (playerInsertIdx <= p.mediaItemCount) {
                p.addMediaItem(playerInsertIdx, buildMediaItem(track))
                pendingPlayNextMediaIndex = playerInsertIdx
            }
        }

        queueEdited()
    }

    fun playNext(track: MusicTrack) {
        insertQueueTrackForPlayNext(track, carried = null, radioOwned = false)
    }

    internal fun playNextAutomixTrack(track: MusicTrack) {
        val take = radioOccurrences.takePoolForQueue(track)
        if (take.removed) _automixItems.value = radioOccurrences.poolTracks()
        insertQueueTrackForPlayNext(track, take.slot, radioOwned = false)
    }

    /**
     * Replaces the queue with [tracks] around the track playing, which goes on uninterrupted, as a
     * linked device's `cmd queue` asks. False when nothing is loaded. With [newQueue] the swap starts
     * a queue of its own, named [sourceName]; without it, it is an edit of the queue playing.
     */
    fun replaceQueue(
        tracks: List<MusicTrack>,
        newQueue: Boolean = false,
        sourceName: String? = null,
    ): Boolean {
        val current = _currentTrack.value ?: return false
        val (before, after) = aroundCurrent(tracks) { it.videoId == current.videoId }
        val replaced = before + current + after
        _queue.value = replaced
        radioOccurrences.replaceQueue(replaced, preserve = !newQueue)
        syncRadioReasons()
        queueShadowTracker.replaceAll(replaced, "replaceQueue")
        playerItemFiles = emptyMap()
        player?.replaceAround(before.map { buildMediaItem(it) }, after.map { buildMediaItem(it) }) { buildMediaItem(current) }
        if (newQueue) {
            clearPendingPlayNext()
            _radioStationActive.value = false
            sourceName?.let { _playingFrom.value = it }
            _newQueueAroundCurrent.tryEmit(Unit)
        }
        triggerQueueSave()
        return true
    }

    /** Gives every queued copy of [videoId] the [artists] a lookup found, so the queue saves them too. */
    fun updateArtists(
        videoId: String,
        artists: List<MusicArtist>,
    ) {
        if (artists.isEmpty()) return

        fun MusicTrack.credited() =
            if (this.videoId == videoId) copy(artists = artists, channelId = channelId.ifBlank { artists.first().id.orEmpty() }) else this
        val updated = _queue.value.map { it.credited() }
        _currentTrack.value?.takeIf { it.videoId == videoId }?.let { _currentTrack.value = it.credited() }
        if (updated != _queue.value) {
            _queue.value = updated
            radioOccurrences.updateQueueTracks(updated)
            syncRadioReasons()
            queueShadowTracker.replaceAll(updated, "updateArtists")
            triggerQueueSave()
        }
    }

    /** Fills in the queued songs that were known only by their id with [details]' titles, artists and art. */
    fun fillDetails(details: Map<String, MusicTrack>) {
        val current = _currentTrack.value ?: return
        val filled = _queue.value.map { track -> details[track.videoId]?.takeIf { track.title.isEmpty() } ?: track }
        if (filled == _queue.value && current.title.isNotEmpty()) return
        details[current.videoId]?.takeIf { current.title.isEmpty() }?.let { _currentTrack.value = it }
        replaceQueue(filled)
    }

    /**
     * Shows the music session of the device the user drives from here: its queue and song, loaded
     * but stopped, so the players show it and playing here later starts from it. The session reports
     * that device's play state and position ([PlaybackTarget.followed]).
     */
    fun follow(
        tracks: List<MusicTrack>,
        index: Int,
        position: Long,
        duration: Long,
    ) {
        val track = tracks.getOrNull(index) ?: return
        scope.launch {
            player?.let { p ->
                if (_queue.value.map { it.videoId } != tracks.map { it.videoId } || p.mediaItemCount != tracks.size) {
                    p.stop()
                    playerItemFiles = emptyMap()
                    p.setMediaItems(tracks.map { buildMediaItem(it) }, index, position)
                } else if (p.currentMediaItemIndex != index) {
                    p.seekTo(index, position)
                }
            }
            clearPendingPlayNext()
            _queue.value = tracks
            radioOccurrences.replaceQueue(tracks, preserve = false)
            syncRadioReasons()
            queueShadowTracker.replaceAll(tracks, "follow")
            _currentQueueIndex.value = index
            _currentTrack.value = track
            _playerState.value = _playerState.value.copy(duration = duration, isPreparing = false)
        }
    }

    private fun appendQueueTrack(
        track: MusicTrack,
        carried: RadioReasonSlot?,
        radioOwned: Boolean,
    ) {
        val currentQ = _queue.value.toMutableList()
        currentQ.add(track)
        _queue.value = currentQ
        radioOccurrences.queueAdd(null, track, carried, radioOwned)
        syncRadioReasons()
        queueShadowTracker.append(track, currentQ, "addToQueue")

        player?.let { p ->
            p.addMediaItem(buildMediaItem(track))
        }

        queueEdited()
    }

    fun addToQueue(track: MusicTrack) {
        appendQueueTrack(track, carried = null, radioOwned = false)
    }

    internal fun addAutomixTrackToQueue(
        track: MusicTrack,
        radioOwned: Boolean = false,
    ) {
        val take = radioOccurrences.takePoolForQueue(track)
        if (take.removed) _automixItems.value = radioOccurrences.poolTracks()
        appendQueueTrack(track, take.slot, radioOwned)
    }

    fun playNext() {
        PlaybackTarget.current?.let { return it.command("next") }
        val idx = skipBaseIndex()
        when {
            idx != -1 && idx < _queue.value.size - 1 -> {
                skipTo(idx + 1)
            }

            idx == _queue.value.size - 1 && _radioStationActive.value -> {
                (player as? MediaController)?.let(Media3MusicService::requestRadioNext)
            }
        }
    }

    fun playPrevious() {
        PlaybackTarget.current?.let { return it.command("previous") }
        scope.launch {
            val idx = skipBaseIndex()

            if (pendingSkip == null && (player?.currentPosition ?: 0) > 3000) {
                player?.seekTo(0)
                return@launch
            }

            if (idx > 0) skipTo(idx - 1)
        }
    }

    /** A new play replaces whatever a skip was still on its way to. */
    private fun dropPendingSkip() {
        pendingSkip?.let { Log.d("EnhancedMusicPlayer", "Skip to ${it.mediaId} dropped by a new play") }
        skipJob?.cancel()
        heldSkipLimit?.cancel()
        queueHold?.cancel()
        pendingSkip = null
    }

    /**
     * A song picked while another plays: the player keeps the old song until the service has moved it
     * to a fade tail, so it plays on while the new queue loads (#2163). Meanwhile the app already shows
     * the new song, as for a held skip.
     */
    private fun replaceQueueAfterHold(
        controller: MediaController,
        track: MusicTrack,
        mediaItems: List<MediaItem>,
        index: Int,
        positionMs: Long,
    ) {
        pendingSkip = mediaItems.getOrNull(index)?.let { PendingSkip(index, it.mediaId) }
        _currentPosition.value = 0L
        _playerState.value = _playerState.value.copy(position = 0L, duration = track.duration * 1000L)
        queueHold =
            scope.launch {
                val held =
                    try {
                        withTimeoutOrNull(QUEUE_HOLD_LIMIT_MS) {
                            Media3MusicService.queueHeld(Media3MusicService.holdForNewQueue(controller).await())
                        } == true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("EnhancedMusicPlayer", "The service didn't answer the new queue's hold", e)
                        false
                    }
                if (player !== controller) return@launch
                Log.d("EnhancedMusicPlayer", "New queue at ${track.videoId}, old song held for a fade: $held")
                if (!held) {
                    controller.stop()
                    controller.clearMediaItems()
                }
                controller.setMediaItems(mediaItems, index, positionMs)
                controller.prepare()
                controller.play()
            }
    }

    private fun skipBaseIndex(): Int = pendingSkip?.index ?: currentPlaybackQueueIndex()

    /**
     * Next and Previous: what the player shows changes at once, then the player seeks to the entry
     * it already holds, which keeps its queue and its loaded audio. See [MusicSkipPolicy] for when
     * it has to be rebuilt instead.
     */
    private fun skipTo(index: Int) {
        val track = _queue.value.getOrNull(index) ?: return
        Log.d("EnhancedMusicPlayer", "Skip pressed, to ${track.videoId} at $index")
        pendingSkip = PendingSkip(index, track.videoId)
        _currentTrack.value = track
        _currentQueueIndex.value = index
        _currentPosition.value = 0L
        _playerState.value = _playerState.value.copy(position = 0L, duration = track.duration * 1000L)
        skipJob?.cancel()
        heldSkipLimit?.cancel()
        skipJob =
            scope.launch {
                val stored =
                    try {
                        readSkipStored?.invoke(track)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("EnhancedMusicPlayer", "Could not read what a skip to ${track.videoId} needs", e)
                        null
                    }
                val route = skipRoute(index, track, stored)
                Log.d(
                    "EnhancedMusicPlayer",
                    "Skip to ${track.videoId}: $route, queue ${_queue.value.size}, player ${player?.mediaItemCount}",
                )
                val controller = player
                if (route == MusicSkipPolicy.Route.SEEK && controller != null) {
                    seekToQueueEntry(controller, index, track)
                } else {
                    pendingSkip = null
                    setPendingTrack(track)
                    _playerEvents.emit(PlayerEvent.RequestPlayTrack(track))
                }
            }
    }

    private fun skipRoute(
        index: Int,
        track: MusicTrack,
        stored: MusicSkipPolicy.Stored?,
    ): MusicSkipPolicy.Route {
        val queue = _queue.value
        val isLocal = LocalMediaIds.isLocal(track.videoId)
        return MusicSkipPolicy.route(
            MusicSkipPolicy.Facts(
                targetIndex = index,
                targetId = track.videoId,
                queueIds = queue.map { it.videoId },
                playerIds = player?.let { p -> List(p.mediaItemCount) { p.getMediaItemAt(it).mediaId } },
                playerStopped = player?.playbackState == Player.STATE_IDLE,
                drivesAnotherDevice = PlaybackTarget.current != null,
                restoredPositionPending = resumePosition != null,
                storageRead = stored != null,
                savedPositionMs = stored?.resumePositionMs ?: 0L,
                downloadMatchesPlayer = isLocal || stored?.downloadedFile == playerItemFiles[track.videoId],
                localInMixedQueue = isLocal && !queue.all { LocalMediaIds.isLocal(it.videoId) },
            ),
        )
    }

    private fun seekToQueueEntry(
        controller: Player,
        index: Int,
        track: MusicTrack,
    ) {
        queueStarts++
        clearPendingPlayNext()
        if (controller is MediaController) {
            Media3MusicService.requestSkip(controller, index, track.videoId)
            awaitHeldSkip(controller, index)
        } else {
            pendingSkip = null
            controller.seekTo(index, 0L)
            controller.play()
        }
        scope.launch { _playerEvents.emit(PlayerEvent.SkippedOnPlayer(track)) }
    }

    /** The player moves when the service says so, and if the song left the queue meanwhile it never does. */
    private fun awaitHeldSkip(
        controller: Player,
        index: Int,
    ) {
        if (controller.currentMediaItemIndex == index) {
            pendingSkip = null
            updatePlayerState()
            return
        }
        heldSkipLimit =
            scope.launch {
                kotlinx.coroutines.delay(HELD_SKIP_LIMIT_MS)
                pendingSkip = null
                controller.currentMediaItem?.let { syncCurrentTrackFromMediaItem(controller, it) }
                updatePlayerState()
            }
    }

    /** The bar's swipe to the song before: a Previous that goes back whatever the position. */
    fun playPreviousTrack() {
        val idx = skipBaseIndex()
        if (idx <= 0) return
        PlaybackTarget.current?.let { return it.play(_queue.value.map(MusicTrack::videoId), idx - 1, music = true) }
        skipTo(idx - 1)
    }

    fun playFromQueue(index: Int) {
        val queue = _queue.value
        PlaybackTarget.current?.let { return it.play(queue.map(MusicTrack::videoId), index, music = true) }
        if (index in queue.indices) {
            dropPendingSkip()
            clearPendingPlayNext()
            val track = queue[index]
            setPendingTrack(track)
            scope.launch { _playerEvents.emit(PlayerEvent.RequestPlayTrack(track)) }
        }
    }

    /**
     * Plays an entry the player already holds without rebuilding the queue. Radio suggestions use
     * this so taking one cannot turn its tail into a fresh station seed.
     */
    fun playQueuedEntry(index: Int) {
        val queue = _queue.value
        val track = queue.getOrNull(index) ?: return
        val p = player
        if (p == null || index !in 0 until p.mediaItemCount) {
            skipTo(index)
            return
        }
        dropPendingSkip()
        clearPendingPlayNext()
        _currentQueueIndex.value = index
        _currentTrack.value = track
        _currentPosition.value = 0L
        _playerState.value = _playerState.value.copy(position = 0L, duration = track.duration * 1000L)
        p.seekTo(index, 0L)
        p.play()
    }

    /** The saved queue is already in its shuffled order, so turning the flag back on must not reshuffle it. */
    private fun applySavedShuffle(
        controller: Player?,
        enabled: Boolean,
    ) {
        _shuffleEnabled.value = enabled
        if (controller != null && controller.shuffleModeEnabled != enabled) controller.shuffleModeEnabled = enabled
    }

    /**
     * The player's shuffle flag says whether shuffle is on; turning it on physically rearranges the
     * queue, so the listed order always matches the playback order.
     */
    fun toggleShuffle() {
        scope.launch {
            val controller = player ?: return@launch
            controller.shuffleModeEnabled = !controller.shuffleModeEnabled
        }
    }

    fun toggleRepeat() {
        scope.launch {
            player?.let {
                val newMode =
                    when (it.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                it.repeatMode = newMode
            }
        }
    }

    fun seekTo(position: Long) {
        PlaybackTarget.current?.let { return it.command("seek", position) }
        scope.launch {
            val duration = player?.duration?.takeIf { it > 0 } ?: _playerState.value.duration.takeIf { it > 0 }
            val target = duration?.let { position.coerceIn(0L, it) } ?: position.coerceAtLeast(0L)

            _currentPosition.value = target
            _playerState.value = _playerState.value.copy(position = target)
            player?.seekTo(target)
        }
    }

    fun switchMode(url: String) {
        scope.launch {
            player?.let { p ->
                val currentPos = p.currentPosition
                val wasPlaying = p.isPlaying

                val currentItem = p.currentMediaItem ?: return@let
                val newItem =
                    currentItem
                        .buildUpon()
                        .setUri(Uri.parse(url))
                        .build()

                val currentIndex = p.currentMediaItemIndex
                if (currentIndex >= 0 && currentIndex < p.mediaItemCount) {
                    p.replaceMediaItem(currentIndex, newItem)
                    p.seekTo(currentPos)
                    if (wasPlaying) p.play()
                }
            }
        }
    }

    fun getCurrentPosition(): Long =
        try {
            if (player?.isPlaying == true && pendingSkip == null) {
                player?.currentPosition ?: _currentPosition.value
            } else {
                _currentPosition.value
            }
        } catch (e: Exception) {
            _currentPosition.value
        }

    fun getDuration(): Long = _playerState.value.duration

    fun toggleLike() {
        emitToggleLikeEvent()
    }

    fun setLiked(liked: Boolean) {
        _isLiked.value = liked
    }

    fun emitToggleLikeEvent() {
        scope.launch { _playerEvents.emit(PlayerEvent.RequestToggleLike) }
    }

    fun play() {
        PlaybackTarget.current?.let { return it.command("play") }
        scope.launch {
            player?.let { p ->
                // A followed session is loaded but stopped until it plays here.
                if (p.playbackState == Player.STATE_IDLE) p.prepare()
                p.play()
            }
        }
    }

    fun pause() {
        PlaybackTarget.current?.let { return it.command("pause") }
        scope.launch { player?.pause() }
    }

    fun stop() {
        scope.launch {
            player?.stop()
            _playerState.value =
                _playerState.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                    isPreparing = false,
                    position = 0L,
                )
            _currentPosition.value = 0L
        }
    }

    /** A slider passes [persist] false while dragging and saves once on release. */
    fun setPlaybackSpeed(
        speed: Float,
        persist: Boolean = true,
    ) {
        _playbackSpeed.value = speed
        if (persist) scope.launch { audioSettingsPersistence?.saveSpeed(speed) }

        player?.let { p ->
            val currentPitch = p.playbackParameters.pitch
            p.playbackParameters = PlaybackParameters(speed, currentPitch)
        }
    }

    fun setPlaybackPitch(
        semitones: Float,
        persist: Boolean = true,
    ) {
        _playbackPitch.value = semitones
        if (persist) scope.launch { audioSettingsPersistence?.savePitch(semitones) }

        player?.let { p ->
            val pitch = 2.0.pow(semitones.toDouble() / 12.0).toFloat()
            val currentSpeed = p.playbackParameters.speed
            p.playbackParameters = PlaybackParameters(currentSpeed, pitch)
        }
    }

    private suspend fun restoreAudioSettings() {
        try {
            val settings = audioSettingsPersistence?.settingsFlow?.first() ?: return

            Log.d("EnhancedMusicPlayer", "Restoring audio settings: $settings")

            _playbackSpeed.value = settings.speed
            _playbackPitch.value = settings.pitch

            player?.let { p ->
                val pitch = 2.0.pow(settings.pitch.toDouble() / 12.0).toFloat()
                p.playbackParameters = PlaybackParameters(settings.speed, pitch)
            }
        } catch (e: Exception) {
            Log.e("EnhancedMusicPlayer", "Failed to restore audio settings", e)
        }
    }

    fun isPlaying(): Boolean = _playerState.value.isPlaying

    fun clearCurrentTrack() {
        scope.launch {
            player?.pause()
            player?.stop()
            player?.clearMediaItems()
            resetQueueState()
            (player as? MediaController)?.let(Media3MusicService::requestStop)
        }
    }

    /**
     * Steps aside for video playback without losing the music. The player and its media items stop,
     * so the music service can end, but the song, where it stopped, the queue and its radio picks
     * stay: once the video is gone the mini player is back, paused, and play carries on from there.
     * The saved queue keeps the same spot for the next app start.
     */
    fun parkForVideo() {
        scope.launch {
            val controller = player
            val track = _currentTrack.value
            val position =
                when {
                    controller != null && controller.mediaItemCount > 0 -> controller.currentPosition
                    else -> resumePosition?.takeIf { it.first == track?.videoId }?.second ?: _currentPosition.value
                }
            val duration = _playerState.value.duration
            controller?.pause()
            controller?.stop()
            controller?.clearMediaItems()
            clearPendingPlayNext()
            // Do not requestStop(): the service answers it with onServiceStopped(), which resets the
            // queue this path keeps. The stopped, empty player lets the notification fall away.
            if (track == null) {
                _playerState.value = MusicPlayerState()
                _currentPosition.value = 0L
            } else {
                resumePosition = track.videoId to position
                _currentPosition.value = position
                _playerState.value = MusicPlayerState(duration = duration, position = position)
            }
            triggerQueueSave()
        }
    }

    /**
     * Stops music for a profile switch and lets the service end. The service handles the stop first, then the
     * controller is released, because Android keeps a service alive while a controller is bound to it.
     */
    suspend fun stopForProfileSwitch() =
        withContext(Dispatchers.Main) {
            val controller = player
            controller?.pause()
            controller?.stop()
            controller?.clearMediaItems()
            resetQueueState()
            positionUpdateJob?.cancel()
            (controller as? MediaController)?.let { connected ->
                val stopped = Media3MusicService.requestStop(connected)
                withContext(Dispatchers.IO) { runCatching { stopped.get(STOP_COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS) } }
            }
            controllerFuture?.let(MediaController::releaseFuture)
            controllerFuture = null
            player = null
            _playerInstance.value = null
        }

    /** Called by the service once it has stopped itself, so the UI drops the track it showed. */
    fun onServiceStopped() {
        scope.launch { resetQueueState() }
    }

    private fun resetQueueState() {
        _currentTrack.value = null
        _queue.value = emptyList()
        queueShadowTracker.clear("resetQueueState")
        _automixItems.value = emptyList()
        radioOccurrences.reset()
        syncRadioReasons()
        playContextGenre = null
        pendingRadioSeedId = null
        pendingRadioPlaylistId = null
        pendingStationSeedId = null
        _radioFilters.value = emptyList()
        _radioLoading.value = false
        _radioStationActive.value = false
        _currentQueueIndex.value = 0
        clearPendingPlayNext()
        skipJob?.cancel()
        heldSkipLimit?.cancel()
        queueHold?.cancel()
        pendingSkip = null
        playerItemFiles = emptyMap()
        _currentPosition.value = 0L
        _playingFrom.value = "Flow Music"
        _playerState.value = MusicPlayerState()
    }

    /** A song taken out of the queue, with what [restoreToQueue] needs to put it back. */
    data class RemovedQueueTrack(
        val track: MusicTrack,
        val index: Int,
        internal val queueAfter: List<String>,
        internal val radioSlot: RadioReasonSlot? = null,
    )

    /** Takes the song at [index] out of the queue; null for the playing song or an index the queue lacks. */
    fun removeFromQueue(index: Int): RemovedQueueTrack? {
        val removal = PlaylistQueueOrder.removeAt(_queue.value, _currentQueueIndex.value, index) ?: return null
        _queue.value = removal.queue.items
        val removedSlot = radioOccurrences.queueRemove(index)
        syncRadioReasons()
        queueShadowTracker.remove(index, removal.queue.items, "removeFromQueue")
        _currentQueueIndex.value = removal.queue.currentIndex
        when {
            pendingPlayNextMediaIndex == index -> clearPendingPlayNext()
            pendingPlayNextMediaIndex > index -> pendingPlayNextMediaIndex--
        }
        player?.let { p -> if (index < p.mediaItemCount) p.removeMediaItem(index) }
        queueEdited()
        return RemovedQueueTrack(removal.removedItem, index, removal.queue.items.map { it.videoId }, removedSlot)
    }

    /**
     * Puts [removed] back where it was. Songs added at the end since then are fine; any other change
     * to the queue means its place no longer exists, and the undo does nothing.
     */
    fun restoreToQueue(removed: RemovedQueueTrack) {
        val queue = _queue.value
        if (queue.take(removed.queueAfter.size).map { it.videoId } != removed.queueAfter) return
        val index = removed.index.coerceIn(0, queue.size)
        val restored = queue.toMutableList().apply { add(index, removed.track) }
        _queue.value = restored
        val carried = removed.radioSlot?.takeIf { !radioOccurrences.containsOccurrence(it.id) }
        radioOccurrences.queueAdd(index, removed.track, carried, radioOwned = false)
        syncRadioReasons()
        queueShadowTracker.insert(index, removed.track, restored, "restoreToQueue")
        if (index <= _currentQueueIndex.value) _currentQueueIndex.value += 1
        if (pendingPlayNextMediaIndex >= index) pendingPlayNextMediaIndex++
        player?.let { p -> if (index <= p.mediaItemCount) p.addMediaItem(index, buildMediaItem(removed.track)) }
        queueEdited()
    }

    fun moveMediaItem(
        fromIndex: Int,
        toIndex: Int,
    ) {
        scope.launch {
            val moved = PlaylistQueueOrder.move(_queue.value, _currentQueueIndex.value, fromIndex, toIndex) ?: return@launch
            _queue.value = moved.items
            radioOccurrences.moveQueue(fromIndex, toIndex)
            syncRadioReasons()
            queueShadowTracker.move(fromIndex, toIndex, moved.items, "moveMediaItem")
            // The player reports no transition when songs move around the playing one, so the index follows here.
            _currentQueueIndex.value = moved.currentIndex
            clearPendingPlayNext()

            player?.let { p ->
                if (fromIndex < p.mediaItemCount && toIndex < p.mediaItemCount) {
                    p.moveMediaItem(fromIndex, toIndex)
                }
            }
            queueEdited()
        }
    }

    fun insertMediaItem(
        index: Int,
        track: MusicTrack,
    ) {
        scope.launch {
            val currentQ = _queue.value.toMutableList()
            val insertIndex = index.coerceIn(0, currentQ.size)
            currentQ.add(insertIndex, track)
            _queue.value = currentQ
            radioOccurrences.queueAdd(insertIndex, track, carried = null, radioOwned = false)
            syncRadioReasons()
            queueShadowTracker.insert(insertIndex, track, currentQ, "insertMediaItem")
            if (pendingPlayNextMediaIndex >= insertIndex) {
                pendingPlayNextMediaIndex++
            }

            player?.let { p ->
                if (insertIndex <= p.mediaItemCount) {
                    p.addMediaItem(insertIndex, buildMediaItem(track))
                }
            }
            queueEdited()
        }
    }
}

data class MusicPlayerState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isPreparing: Boolean = false,
    val isReady: Boolean = false,
    val playWhenReady: Boolean = false,
    val duration: Long = 0,
    val position: Long = 0,
)

private const val PRECISE_POSITION_INTERVAL_MS = 250L
private const val COARSE_POSITION_INTERVAL_MS = 1_000L
private const val PLAYING_SAVE_INTERVAL_MS = 30_000L

/** Longer than the service waits for a tail, so it only ends a skip whose song left the queue. */
private const val HELD_SKIP_LIMIT_MS = 3_000L

/** Longer than the service waits for a tail, so a new queue goes ahead even if the service never answers. */
private const val QUEUE_HOLD_LIMIT_MS = 2_000L

/** [savedCode] is how a saved queue writes the mode; [playerMode] is Media3's own value for it. */
enum class RepeatMode(
    val savedCode: Int,
    val playerMode: Int,
) {
    OFF(0, Player.REPEAT_MODE_OFF),
    ALL(1, Player.REPEAT_MODE_ALL),
    ONE(2, Player.REPEAT_MODE_ONE),
    ;

    companion object {
        fun fromPlayer(mode: Int): RepeatMode = entries.firstOrNull { it.playerMode == mode } ?: OFF
    }
}
