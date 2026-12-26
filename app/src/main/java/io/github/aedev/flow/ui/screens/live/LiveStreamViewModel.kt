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
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import io.github.aedev.flow.data.video.browse.EpisodeRouteResolver
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.strictRecipePlaybackDataSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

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
        private val recipeResolver: VideoRecipeResolver,
        private val catalogDiscovery: RedBullCatalogDiscovery? = null,
        private val nativeDiscovery: NativeProviderCatalogDiscovery? = null,
        private val episodeRouteResolver: EpisodeRouteResolver? = null,
        private val playerPreferences: PlayerPreferences? = null,
    ) : ViewModel() {
        constructor(
            savedStateHandle: SavedStateHandle,
            context: Context,
            sources: LiveSources,
            chatReader: LiveChatReader,
        ) : this(
            savedStateHandle = savedStateHandle,
            context = context,
            sources = sources,
            chatReader = chatReader,
            recipeResolver = unavailableRecipeResolver,
        )

        val channel: LiveChannel? =
            LivePlatform.of(savedStateHandle.get<String>(ARG_PLATFORM).orEmpty())?.let { platform ->
                savedStateHandle.get<String>(ARG_LOGIN)?.let { LiveLinks.parse(LiveLinks.webUrl(LiveChannel(platform, it))) }
            }

        private val recipeRoute = LiveRecipeRouteState(savedStateHandle, nativeDiscovery, catalogDiscovery)

        private var revalidatedRecipe: LiveRecipeInfo? = null

        val recipe: LiveRecipeInfo?
            get() = revalidatedRecipe ?: recipeRoute.initialInfo

        private val isLivePlayback: Boolean
            get() = if (recipeRoute.isRecipeMode) recipe?.isLive == true else true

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

        /** Fork (Dec 12 review): the saved Live chat switch; off means no chat socket and no emote fetch. */
        private val chatAllowed: Flow<Boolean> = playerPreferences?.liveChatEnabled ?: flowOf(true)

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

        /** Fork: times the playlist ended and a re-lookup still called the channel live. */
        private var endedInARow = 0

        /** An automatic re-lookup is running with the old picture still up (D1 Q4); the stream it finds plays next. */
        private var relooking = false

        /** Where Retry picks a failed film back up; live streams rejoin the live edge instead. */
        private var resumeRecipeAtMs: Long? = null

        private val recipePlaybackRecovery = LiveRecipePlaybackRecovery()

        private val recipeLoader =
            LiveRecipeLoader(
                recipeResolver = recipeResolver,
                catalogDiscovery = catalogDiscovery,
                nativeDiscovery = nativeDiscovery,
                episodeRouteResolver = episodeRouteResolver,
                currentRevision = { loadRevision },
                publishLoad = { _load.value = it },
                publishRecipe = { revalidatedRecipe = it },
                playRecipe = this::playRecipe,
            )

        /** The stream's own player, made on first play and kept across rotation. */
        var player: ExoPlayer? = null
            private set
        private var playerRecipeId: String? = null
        internal var playerFactory: ((String?) -> ExoPlayer)? = null

        /** The viewer's own Retry: a fresh try, with the silent re-lookups a newly opened stream gets. */
        fun retry() {
            errorsInARow = 0
            endedInARow = 0
            start()
        }

        /**
         * Whether a picture is up and its stream in hand: not the error screen or the first lookup (sound must
         * never start behind those), and not an automatic re-lookup, whose new stream plays as the viewer wants.
         */
        private val mayResume: Boolean
            get() = (_load.value is LiveLoad.Ready || _load.value is LiveLoad.ReadyRecipe) && !relooking

        /** The screen came to the front (true) or left it (false): play and read chat only while in front. */
        fun setInFront(front: Boolean) {
            inFront.value = front
            val player = player ?: return
            if (front) {
                // Resume at the live edge only if the viewer wants playback; a manual pause
                // survives rotation and backgrounding until they press play themselves.
                if (_userWantsPlay.value && mayResume) {
                    if (recipeRoute.isRecipeMode && !isLivePlayback) {
                        player.play()
                    } else {
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.play()
                    }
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
            // buffering/audio while the screen is not in front, or re-prepare a stream being looked up again.
            if (inFront.value && mayResume) {
                if (recipeRoute.isRecipeMode && !isLivePlayback) {
                    // Play after the credits means watch it again, not a silent no-op at the end.
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                    player.play()
                } else {
                    player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                }
            }
        }

        /** Moves a film by [deltaMs]; live streams have no position worth moving. */
        fun skipBy(deltaMs: Long) {
            val player = player ?: return
            if (isLivePlayback || !player.isCurrentMediaItemSeekable) return
            player.seekTo(LivePlaybackPolicy.skipTarget(player.currentPosition, deltaMs, player.duration))
        }

        fun seekTo(positionMs: Long) {
            val player = player ?: return
            if (isLivePlayback || !player.isCurrentMediaItemSeekable) return
            player.seekTo(LivePlaybackPolicy.skipTarget(positionMs, 0L, player.duration))
        }

        /** Locks the picture to [choice], or lets the player choose when null. */
        fun selectQuality(choice: LiveQuality?) {
            val player = player ?: return
            _quality.value = choice
            val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            var found = false
            if (choice != null) {
                for (group in player.currentTracks.groups) {
                    if (group.type != C.TRACK_TYPE_VIDEO) continue
                    val index = (0 until group.length).firstOrNull { qualityOf(group, it) == choice } ?: continue
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    found = true
                    break
                }
            }
            if (choice != null && !found && player.currentTracks.containsType(C.TRACK_TYPE_VIDEO)) _quality.value = null
            player.trackSelectionParameters = builder.build()
        }

        /**
         * Looks the channel up and plays it. [keepScreen] is the automatic retry after a playlist
         * error: the picture and chat stay up while the lookup runs, so a hiccup does not flash the
         * whole page to a spinner and drop the chat scroll (D1 Q4).
         */
        private fun start(keepScreen: Boolean = false) {
            if (recipeRoute.isRecipeMode) {
                startRecipe()
                return
            }
            val channel = channel ?: return run { _load.value = LiveLoad.Failed(LiveFailure.NOT_FOUND) }
            loadJob?.cancel()
            // Only the newest request may publish or play; a cancelled lookup that returns
            // anyway (or a late success after retry/replace) must not touch the player.
            val revision = ++loadRevision
            if (!keepScreen || _load.value !is LiveLoad.Ready) _load.value = LiveLoad.Loading
            relooking = keepScreen
            loadJob =
                viewModelScope.launch {
                    val stream =
                        try {
                            resolveRidingOut(channel, keepScreen)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            if (revision == loadRevision) {
                                relooking = false
                                _load.value = LiveLoad.Failed(failure(e))
                            }
                            return@launch
                        }
                    if (revision != loadRevision) return@launch
                    relooking = false
                    play(stream)
                    _load.value = LiveLoad.Ready(stream)
                    if (!chatAllowed.first()) return@launch
                    val fetchedEmotes = sources.emotes(stream)
                    if (revision == loadRevision) emotes.value = fetchedEmotes
                }
        }

        /**
         * Fork: a re-lookup after the playlist failed rides out a short network drop (a tunnel, a Wi-Fi handoff)
         * with the picture and chat still up, instead of ending on the error screen at the first failed lookup.
         */
        private suspend fun resolveRidingOut(
            channel: LiveChannel,
            keepScreen: Boolean,
        ): LiveStream {
            var waitMs = RELOOK_FIRST_WAIT_MS
            repeat(if (keepScreen) RELOOK_NETWORK_TRIES else 0) {
                try {
                    return sources.resolve(channel)
                } catch (_: IOException) {
                    delay(waitMs)
                    waitMs *= 2
                }
            }
            return sources.resolve(channel)
        }

        private fun startRecipe() {
            loadJob?.cancel()
            val revision = ++loadRevision
            val plan =
                prepareLiveRecipeStart(
                    rawRecipeId = recipeRoute.rawRecipeId,
                    request = recipeRoute.request,
                    recipe = recipe,
                )
            _load.value = LiveLoad.Loading
            val fallbackPlans =
                recipeRoute.fallbackRequests.map { fallback ->
                    prepareLiveRecipeStart(
                        rawRecipeId = fallback.recipeId,
                        request = fallback,
                        recipe = initialLiveRecipeInfo(fallback, nativeDiscovery, catalogDiscovery),
                    )
                }
            val plans = listOf(plan) + fallbackPlans
            recipePlaybackRecovery.start(plans)
            loadJob =
                viewModelScope.launch {
                    recipeLoader.loadRecipePlan(
                        plans = plans,
                        revision = revision,
                        onPlanReady = recipePlaybackRecovery::onPlanReady,
                    )
                }
        }

        private fun resumeRecipePlanAfterPlaybackFailure(
            plans: List<LiveRecipeStartPlan>,
            startIndex: Int,
        ) {
            loadJob?.cancel()
            val revision = ++loadRevision
            _load.value = LiveLoad.Loading
            loadJob =
                viewModelScope.launch {
                    recipeLoader.loadRecipePlan(
                        plans = plans,
                        revision = revision,
                        startIndex = startIndex,
                        onPlanReady = recipePlaybackRecovery::onPlanReady,
                    )
                }
        }

        private fun playRecipe(
            recipeId: String,
            playlistUrl: String,
            mimeType: String = MimeTypes.APPLICATION_M3U8,
        ) {
            val player =
                player?.takeIf { playerRecipeId == recipeId } ?: run {
                    releasePlayer()
                    newPlayer(recipeId).also {
                        player = it
                        playerRecipeId = recipeId
                    }
                }
            val item =
                MediaItem
                    .Builder()
                    .setUri(playlistUrl)
                    .setMimeType(media3PlaybackMimeType(mimeType))
                    .build()
            val resumeAt = resumeRecipeAtMs.takeIf { !isLivePlayback }
            resumeRecipeAtMs = null
            if (resumeAt != null) player.setMediaItem(item, resumeAt) else player.setMediaItem(item)
            player.prepare()
            player.playWhenReady = inFront.value && _userWantsPlay.value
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

        private fun newPlayer(recipeId: String? = null): ExoPlayer {
            val created = playerFactory?.invoke(recipeId) ?: buildPlayer(recipeId)
            created.addListener(playerListenerFor(created))
            return created
        }

        private fun buildPlayer(recipeId: String?): ExoPlayer {
            val dataSourceFactory =
                if (recipeId == null) {
                    OkHttpDataSource.Factory(sources.http).setUserAgent(BROWSER_AGENT)
                } else {
                    strictRecipePlaybackDataSourceFactory(recipeId)
                }
            return ExoPlayer
                .Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .setAudioAttributes(MOVIE_AUDIO, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
        }

        private fun playerListenerFor(source: ExoPlayer): Player.Listener =
            object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    if (player !== source) return
                    _qualities.value =
                        tracks.groups
                            .filter { it.type == C.TRACK_TYPE_VIDEO }
                            .flatMap { group -> (0 until group.length).mapNotNull { qualityOf(group, it) } }
                            .distinct()
                            .sortedWith(compareByDescending<LiveQuality> { it.height }.thenByDescending { it.frameRate })
                    // A reload brings new track groups that the picked quality's override no longer reaches:
                    // pick it again on them, or fall back to Auto (and say so) when the new stream lacks it.
                    if (tracks.containsType(C.TRACK_TYPE_VIDEO)) _quality.value?.let(::selectQuality)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (player !== source) return
                    if (playbackState == Player.STATE_READY) errorsInARow = 0
                    // Fork: a playlist that ends means the broadcast stopped; a re-lookup shows the channel offline.
                    if (playbackState == Player.STATE_ENDED && !recipeRoute.isRecipeMode && _load.value is LiveLoad.Ready) {
                        endedInARow++
                        if (endedInARow <=
                            MAX_AUTO_RETRIES
                        ) {
                            start(keepScreen = true)
                        } else {
                            _load.value = LiveLoad.Failed(LiveFailure.OFFLINE)
                        }
                    }
                }

                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    if (player !== source) return
                    // Unplugged headphones or another app's audio: the pause is the viewer's now,
                    // so coming back to the screen must not restart sound from the speaker.
                    if (!playWhenReady && LivePlaybackPolicy.systemPauseKeepsPaused(reason)) {
                        _userWantsPlay.value = false
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (player !== source) return
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        source.seekToDefaultPosition()
                        source.prepare()
                        return
                    }
                    if (recipeRoute.isRecipeMode) {
                        if (_load.value is LiveLoad.ReadyRecipe) {
                            resumeRecipeAtMs =
                                LivePlaybackPolicy.recipeResumePosition(isLivePlayback, source.currentPosition, source.duration)
                            when (val decision = recipePlaybackRecovery.onPlaybackError(error.errorCode)) {
                                is LiveRecipePlaybackDecision.Continue -> {
                                    // The next recipe has its own playback allowlist; rebuild the player so its
                                    // strict data source is scoped to that recipe, not the failed one.
                                    releasePlayer()
                                    resumeRecipePlanAfterPlaybackFailure(decision.plans, decision.startIndex)
                                }

                                is LiveRecipePlaybackDecision.Stop -> {
                                    _load.value = LiveLoad.Failed(decision.failure, isRecipe = true)
                                }
                            }
                        }
                        return
                    }
                    // The playlist went away: the stream ended or its token ran out. Looking the channel up
                    // again tells which, and plays on if it's still live. Twice in a row is enough.
                    errorsInARow++
                    if (errorsInARow <= MAX_AUTO_RETRIES) start(keepScreen = true) else _load.value = LiveLoad.Failed(LiveFailure.NETWORK)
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
                combine(
                    _load,
                    inFront,
                    chatAllowed,
                ) { load, front, allowed -> (load as? LiveLoad.Ready)?.stream?.takeIf { front && allowed } }
                    // A fresh lookup of the same channel (an automatic retry) keeps the chat socket and lines.
                    .distinctUntilChanged { old, new -> old?.channel == new?.channel && old?.chatroomId == new?.chatroomId }
                    .flatMapLatest { stream ->
                        // Fork: a new read starts unconnected, so coming back doesn't say connected while it reconnects.
                        if (stream != null && buffer.connecting()) _chat.value = LiveChatState(buffer.lines(), buffer.status)
                        stream?.let { chatReader.read(it) { emotes.value } } ?: emptyFlow()
                    }.collect { event ->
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

        private fun releasePlayer() {
            val released = player ?: return
            player = null
            playerRecipeId = null
            released.release()
        }

        override fun onCleared() {
            releasePlayer()
        }

        companion object {
            const val ARG_PLATFORM = "platform"
            const val ARG_LOGIN = "login"
            const val ARG_RECIPE_ID = "recipeId"
            const val ARG_RECIPE_KIND = "recipeKind"
            const val ARG_RECIPE_CATEGORY = "recipeCategory"
            const val ARG_RECIPE_TARGET = "recipeTarget"
            const val ARG_RECIPE_EXPECTED_CONTENT_ID = "recipeExpectedContentId"
            const val ARG_RECIPE_EPISODE_NAME = "recipeEpisodeName"
            const val ARG_RECIPE_FALLBACKS = "recipeFallbacks"
            private const val PUBLISH_EVERY_MS = 250L
            private const val MAX_AUTO_RETRIES = 2
            private const val RELOOK_NETWORK_TRIES = 3
            private const val RELOOK_FIRST_WAIT_MS = 2_000L
            private val MOVIE_AUDIO =
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
        }
    }

private val unavailableRecipeResolver =
    VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) }
