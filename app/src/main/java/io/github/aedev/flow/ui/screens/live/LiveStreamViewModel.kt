package io.github.aedev.flow.ui.screens.live

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.live.EmoteSet
import io.github.aedev.flow.data.live.LiveChannel
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveLine
import io.github.aedev.flow.data.live.LiveLinks
import io.github.aedev.flow.data.live.LivePlatform
import io.github.aedev.flow.data.live.LiveSources
import io.github.aedev.flow.data.live.LiveStream
import io.github.aedev.flow.data.live.LiveStreamError
import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Loading a channel: still looking, playing, or why not. */
sealed interface LiveLoad {
    data object Loading : LiveLoad

    data class Ready(
        val stream: LiveStream,
    ) : LiveLoad

    data class Failed(
        val reason: LiveFailure,
    ) : LiveLoad
}

enum class LiveFailure { OFFLINE, NOT_FOUND, REFUSED, NETWORK }

/** One picture size the stream offers, as Twitch and Kick name them: 1080p60, 720p, 160p. */
data class LiveQuality(
    val height: Int,
    val frameRate: Int,
)

/** The chat as drawn: lines oldest first, and the connection's state. */
data class LiveChatState(
    val lines: List<LiveLine> = emptyList(),
    val status: LiveChatStatus = LiveChatStatus.CONNECTING,
)

/**
 * One live channel opened from a link. Plays it in a player of its own and reads its chat while the
 * screen is in front; both stop when it isn't, and everything goes when the screen closes. Nothing is
 * written to disk: no history, no settings, no cache.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class LiveStreamViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        @param:ApplicationContext private val context: Context,
        private val sources: LiveSources,
        private val chatReader: LiveChatReader,
    ) : ViewModel() {
        val channel: LiveChannel? =
            LivePlatform.of(savedStateHandle.get<String>(ARG_PLATFORM).orEmpty())?.let { platform ->
                savedStateHandle.get<String>(ARG_LOGIN)?.let { LiveLinks.parse(LiveLinks.webUrl(LiveChannel(platform, it))) }
            }

        private val _load = MutableStateFlow<LiveLoad>(LiveLoad.Loading)
        val load: StateFlow<LiveLoad> = _load.asStateFlow()

        private val _chat = MutableStateFlow(LiveChatState())
        val chat: StateFlow<LiveChatState> = _chat.asStateFlow()

        private val _qualities = MutableStateFlow<List<LiveQuality>>(emptyList())
        val qualities: StateFlow<List<LiveQuality>> = _qualities.asStateFlow()

        /** The picked quality, or null for Auto. */
        private val _quality = MutableStateFlow<LiveQuality?>(null)
        val quality: StateFlow<LiveQuality?> = _quality.asStateFlow()

        private val emotes = MutableStateFlow(EmoteSet.EMPTY)
        private val inFront = MutableStateFlow(false)

        /**
         * Whether the viewer wants playback, separate from screen visibility. A manual pause
         * sets this false and nothing auto-resumes until [playByUser]; lifecycle foregrounding
         * must never override it (ULTRA-021).
         */
        private val _userWantsPlay = MutableStateFlow(true)
        val userWantsPlay: StateFlow<Boolean> = _userWantsPlay.asStateFlow()

        private var loadJob: Job? = null
        private var loadRevision = 0
        private var errorsInARow = 0

        /** The stream's own player, made on first play and kept across rotation. */
        var player: ExoPlayer? = null
            private set

        fun retry() = start()

        /** The screen came to the front (true) or left it (false): play and read chat only while in front. */
        fun setInFront(front: Boolean) {
            inFront.value = front
            val player = player ?: return
            if (front) {
                // Resume at the live edge only if the viewer wants playback; a manual pause
                // survives rotation and backgrounding until they press play themselves.
                if (_userWantsPlay.value) {
                    player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                }
            } else {
                player.pause()
            }
        }

        /** The viewer pressed pause/play: record intent first, then apply it to the player. */
        fun pauseByUser() {
            _userWantsPlay.value = false
            player?.pause()
        }

        fun playByUser() {
            _userWantsPlay.value = true
            val player = player ?: return
            // Backgrounded: intent alone is recorded; setInFront(true) resumes. Never start
            // buffering/audio while the screen is not in front.
            if (inFront.value) {
                player.seekToDefaultPosition()
                player.prepare()
                player.play()
            }
        }

        /** Locks the picture to [choice], or lets the player choose when null. */
        fun selectQuality(choice: LiveQuality?) {
            val player = player ?: return
            _quality.value = choice
            val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            if (choice != null) {
                for (group in player.currentTracks.groups) {
                    if (group.type != C.TRACK_TYPE_VIDEO) continue
                    val index = (0 until group.length).firstOrNull { qualityOf(group, it) == choice } ?: continue
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    break
                }
            }
            player.trackSelectionParameters = builder.build()
        }

        private fun start() {
            val channel = channel ?: return run { _load.value = LiveLoad.Failed(LiveFailure.NOT_FOUND) }
            loadJob?.cancel()
            // Only the newest request may publish or play; a cancelled lookup that returns
            // anyway (or a late success after retry/replace) must not touch the player.
            val revision = ++loadRevision
            _load.value = LiveLoad.Loading
            loadJob =
                viewModelScope.launch {
                    val stream =
                        try {
                            sources.resolve(channel)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (revision == loadRevision) _load.value = LiveLoad.Failed(failure(e))
                            return@launch
                        }
                    if (revision != loadRevision) return@launch
                    play(stream)
                    _load.value = LiveLoad.Ready(stream)
                    val fetchedEmotes = sources.emotes(stream)
                    if (revision == loadRevision) emotes.value = fetchedEmotes
                }
        }

        private fun play(stream: LiveStream) {
            val player = player ?: newPlayer().also { player = it }
            player.setMediaItem(
                MediaItem
                    .Builder()
                    .setUri(stream.playlistUrl)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build(),
            )
            player.prepare()
            player.playWhenReady = inFront.value && _userWantsPlay.value
        }

        private fun newPlayer(): ExoPlayer {
            val dataSource = OkHttpDataSource.Factory(sources.http).setUserAgent(BROWSER_AGENT)
            return ExoPlayer
                .Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
                .setAudioAttributes(MOVIE_AUDIO, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
                .apply { addListener(playerListener) }
        }

        private val playerListener =
            object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    _qualities.value =
                        tracks.groups
                            .filter { it.type == C.TRACK_TYPE_VIDEO }
                            .flatMap { group -> (0 until group.length).mapNotNull { qualityOf(group, it) } }
                            .distinct()
                            .sortedWith(compareByDescending<LiveQuality> { it.height }.thenByDescending { it.frameRate })
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) errorsInARow = 0
                }

                override fun onPlayerError(error: PlaybackException) {
                    val player = player ?: return
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        player.seekToDefaultPosition()
                        player.prepare()
                        return
                    }
                    // The playlist went away: the stream ended or its token ran out. Looking the channel up
                    // again tells which, and plays on if it's still live. Twice in a row is enough.
                    errorsInARow++
                    if (errorsInARow <= MAX_AUTO_RETRIES) start() else _load.value = LiveLoad.Failed(LiveFailure.NETWORK)
                }
            }

        private fun qualityOf(
            group: Tracks.Group,
            index: Int,
        ): LiveQuality? {
            val format = group.getTrackFormat(index)
            if (format.height <= 0) return null
            val rate = if (format.frameRate > 0f) Math.round(format.frameRate) else 0
            return LiveQuality(format.height, rate)
        }

        @kotlin.OptIn(ExperimentalCoroutinesApi::class)
        private fun collectChat() {
            val buffer = LiveChatBuffer()
            var publish: Job? = null
            viewModelScope.launch {
                combine(_load, inFront) { load, front -> (load as? LiveLoad.Ready)?.stream?.takeIf { front } }
                    .flatMapLatest { stream -> stream?.let { chatReader.read(it) { emotes.value } } ?: emptyFlow() }
                    .collect { event ->
                        if (!buffer.apply(event)) return@collect
                        // Busy chats send dozens of lines a second; the list redraws at most four times a second.
                        if (publish?.isActive == true) return@collect
                        publish =
                            launch {
                                delay(PUBLISH_EVERY_MS)
                                _chat.value = LiveChatState(buffer.lines(), buffer.status)
                            }
                    }
            }
        }

        private fun failure(error: Throwable): LiveFailure =
            when (error) {
                is LiveStreamError.Offline -> LiveFailure.OFFLINE
                is LiveStreamError.NotFound -> LiveFailure.NOT_FOUND
                is LiveStreamError.Refused -> LiveFailure.REFUSED
                else -> LiveFailure.NETWORK
            }

        // Last, so every property above is set before the first load starts.
        init {
            start()
            collectChat()
        }

        override fun onCleared() {
            player?.release()
            player = null
        }

        companion object {
            const val ARG_PLATFORM = "platform"
            const val ARG_LOGIN = "login"
            private const val PUBLISH_EVERY_MS = 250L
            private const val MAX_AUTO_RETRIES = 2
            private val MOVIE_AUDIO =
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
        }
    }
