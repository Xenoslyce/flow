package io.github.aedev.flow.ui.components.musicplayer.full

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import io.github.aedev.flow.data.local.MusicPlayerTitleAlign
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.player.RepeatMode
import io.github.aedev.flow.ui.components.layout.navigation.LocalMediaNavigator
import io.github.aedev.flow.ui.components.musicplayer.queue.QueueActions
import io.github.aedev.flow.ui.components.musicplayer.queue.QueueList
import io.github.aedev.flow.ui.components.musicplayer.queue.QueuePullUpSheet
import io.github.aedev.flow.ui.components.musicplayer.queue.QueuePullUpState
import io.github.aedev.flow.ui.components.musicplayer.queue.QueueSheet
import io.github.aedev.flow.ui.components.musicplayer.queue.QueueSummary
import io.github.aedev.flow.ui.components.musicplayer.queue.QueueSwipes
import io.github.aedev.flow.ui.components.shared.SkipDirection
import io.github.aedev.flow.ui.screens.music.MusicPlayerUiState
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import io.github.aedev.flow.ui.theme.GraphiteKeyShape
import io.github.aedev.flow.ui.theme.LocalGraphite
import io.github.aedev.flow.ui.theme.graphiteWell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The artwork slot: the cover (or the music video under it), with the swipe-to-skip carousel. */
@Composable
internal fun NowPlayingArtwork(
    immersive: Boolean,
    isPlaying: Boolean,
    thumbnailUrl: String?,
    trackId: String,
    previousTrack: MusicTrack?,
    nextTrack: MusicTrack?,
    previewDirection: SkipDirection?,
    isLoading: Boolean,
    hideArtwork: Boolean,
    videoShowing: Boolean,
    videoPlayer: Player?,
    animatedArtwork: (@Composable () -> Unit)?,
    viewModel: MusicPlayerViewModel,
    onDragPreviewChange: (SkipDirection?) -> Unit,
    onVideoShowingChange: (Boolean) -> Unit,
    onArtworkLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // No frame and no shadow: the cover shape clips the art edge to edge (OMEGA 3.7, 7.4).
    PlayerArtwork(
        thumbnailUrl = thumbnailUrl,
        trackId = trackId,
        isPlaying = isPlaying,
        previousThumbnailUrl = previousTrack?.highResThumbnailUrl,
        nextThumbnailUrl = nextTrack?.highResThumbnailUrl,
        previewDirection = previewDirection,
        isLoading = isLoading,
        hideArtwork = hideArtwork || immersive || videoShowing,
        hiddenArtworkColor =
            if (immersive || videoShowing) Color.Unspecified else MaterialTheme.colorScheme.surfaceContainerHigh,
        onSkipPrevious = { viewModel.skipToPrevious() },
        onSkipNext = { viewModel.skipToNext() },
        onLongPress = onArtworkLongPress,
        // Fork: under Graphite the art sits in a slim recessed bezel, as on the launcher's Deck.
        modifier =
            if (LocalGraphite.current && !(hideArtwork || immersive || videoShowing)) {
                modifier.graphiteWell(MaterialTheme.colorScheme.surfaceContainerLowest, GraphiteKeyShape).padding(BEZEL)
            } else {
                modifier
            },
        onDragPreviewChange = onDragPreviewChange,
        underlay =
            videoPlayer?.let { player ->
                {
                    PlayerVideo(
                        player = player,
                        cornerRadius = PlayerArtworkCornerRadius,
                        onShowingChange = onVideoShowingChange,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
        overlay = animatedArtwork.takeUnless { immersive },
    )
}

/** Title and artist with like, download and save; a tap on the artist opens them, or a picker for several. */
@Composable
internal fun NowPlayingHeader(
    title: String,
    artist: String,
    track: MusicTrack?,
    uiState: MusicPlayerUiState,
    animateTrackText: Boolean,
    controlScheme: ColorScheme,
    viewModel: MusicPlayerViewModel,
    sheets: FullPlayerSheetState,
    artistScope: CoroutineScope,
    modifier: Modifier = Modifier,
    titleAlign: MusicPlayerTitleAlign = MusicPlayerTitleAlign.START,
) {
    val navigator = LocalMediaNavigator.current
    MaterialTheme(colorScheme = controlScheme) {
        PlayerTrackHeader(
            title = title,
            artist = artist,
            onArtistClick = {
                if (track != null) {
                    artistScope.launch {
                        val artists = viewModel.resolveArtists(track)
                        when {
                            artists.size > 1 -> sheets.artists = artists
                            artists.size == 1 -> navigator.openArtist(artists.first().id.orEmpty())
                        }
                    }
                }
            },
            animateTrackText = animateTrackText,
            showLibraryActions = !MusicIds.isOffYouTube(uiState.currentTrack?.videoId),
            isLiked = uiState.isLiked,
            isDownloaded = uiState.downloadedTrackIds.contains(uiState.currentTrack?.videoId),
            onLikeClick = { viewModel.toggleLike() },
            onDownloadClick = { viewModel.downloadTrack() },
            onAddToPlaylist = { sheets.save = true },
            modifier = modifier,
            titleAlign = titleAlign,
            isDisliked = uiState.isDisliked,
            onDislikeClick = { viewModel.toggleDislike() },
        )
    }
}

/** The wide layout's side pane: Up next or the lyrics, which stop while the player is closed or the sheet covers them. */
@Composable
internal fun NowPlayingSidePane(
    tab: PlayerSidePaneTab,
    onTabChange: (PlayerSidePaneTab) -> Unit,
    onOpenFullLyrics: () -> Unit,
    lyricsBackdrop: Color,
    uiState: MusicPlayerUiState,
    viewModel: MusicPlayerViewModel,
    positionState: State<Long>,
    currentDurationMs: Long,
    isPlayerSheetExpanded: Boolean,
    showLyricsSheet: Boolean,
    queueSwipes: QueueSwipes,
    queueActions: QueueActions,
    modifier: Modifier = Modifier,
    controlScheme: ColorScheme = MaterialTheme.colorScheme,
) {
    PlayerSidePane(
        controlScheme = controlScheme,
        tab = tab,
        onTabChange = onTabChange,
        onOpenFullLyrics = onOpenFullLyrics,
        lyricsBackdrop = lyricsBackdrop,
        upNext = {
            Column(modifier = Modifier.fillMaxSize()) {
                QueueSummary(
                    queue = uiState.queue,
                    currentIndex = uiState.currentQueueIndex,
                    currentDurationMs = currentDurationMs,
                    positionState = positionState,
                    repeats = uiState.repeatMode != RepeatMode.OFF,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                )
                QueueList(
                    queue = uiState.queue,
                    radioTracks = uiState.autoplaySuggestions,
                    radioReasons = uiState.radioReasons,
                    currentIndex = uiState.currentQueueIndex,
                    // The warm tree stays composed while collapsed; the row waveform must not animate there.
                    isPlaying = uiState.isPlaying && isPlayerSheetExpanded,
                    isRadioLoading = uiState.isRadioLoading,
                    endlessRadioEnabled = uiState.endlessRadioEnabled,
                    downloadedTrackIds = uiState.downloadedTrackIds,
                    swipes = queueSwipes,
                    actions = queueActions,
                    modifier = Modifier.weight(1f),
                    clearNavigationBar = false,
                    selectEntry = true,
                )
            }
        },
        lyrics = {
            NowPlayingLyricsPane(
                uiState = uiState,
                viewModel = viewModel,
                accentColor = MaterialTheme.colorScheme.primary,
                backdropColor = lyricsBackdrop,
                positionState = positionState,
                active = isPlayerSheetExpanded && !showLyricsSheet,
            )
        },
        modifier = modifier,
    )
}

/** The queue pulled up over the phone layouts. */
@Composable
internal fun NowPlayingQueueSheet(
    state: QueuePullUpState,
    uiState: MusicPlayerUiState,
    currentDurationMs: Long,
    positionState: State<Long>,
    queueSwipes: QueueSwipes,
    queueActions: QueueActions,
    modifier: Modifier = Modifier,
) {
    QueuePullUpSheet(state, modifier) { cornerRadius, dragHandleModifier ->
        QueueSheet(
            sheetCornerRadius = cornerRadius,
            queue = uiState.queue,
            radioTracks = uiState.autoplaySuggestions,
            radioReasons = uiState.radioReasons,
            currentIndex = uiState.currentQueueIndex,
            currentDurationMs = currentDurationMs,
            positionState = positionState,
            isPlaying = uiState.isPlaying,
            isRadioLoading = uiState.isRadioLoading,
            endlessRadioEnabled = uiState.endlessRadioEnabled,
            shuffleEnabled = uiState.shuffleEnabled,
            repeatMode = uiState.repeatMode,
            downloadedTrackIds = uiState.downloadedTrackIds,
            swipes = queueSwipes,
            actions = queueActions,
            dragHandleModifier = dragHandleModifier,
        )
    }
}

private val BEZEL = 3.dp
