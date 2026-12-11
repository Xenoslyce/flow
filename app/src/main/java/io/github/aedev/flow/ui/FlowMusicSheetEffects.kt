package io.github.aedev.flow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.ui.components.musicplayer.sheet.MusicPlayerSheetState

/**
 * Keeps the music sheet in step with the rest of the shell: which song is loaded, a video taking
 * over the screen, the restored-session setting, and requests to open the player.
 */
@Composable
internal fun FlowMusicSheetEffects(
    musicPlayerSheetState: MusicPlayerSheetState,
    currentMusicTrack: MusicTrack?,
    activeVideoId: String?,
    showRestoredMusicMiniPlayer: Boolean?,
    openMusicPlayerRequest: Int,
    playerVisible: () -> Boolean,
    collapseVideoPlayer: () -> Unit,
) {
    var handledMusicPlayerRequest by remember { mutableIntStateOf(0) }

    // Music a video parked stays in its mini player for after the video, not open over it.
    LaunchedEffect(activeVideoId) {
        if (activeVideoId != null && musicPlayerSheetState.isExpanded) {
            musicPlayerSheetState.collapse()
        }
    }

    val isRestoredMusicQueue by EnhancedMusicPlayerManager.isRestoredQueue.collectAsStateWithLifecycle()
    val hidesRestoredMusic = hidesRestoredMusicMiniPlayer(showRestoredMusicMiniPlayer, isRestoredMusicQueue)
    LaunchedEffect(currentMusicTrack, showRestoredMusicMiniPlayer, hidesRestoredMusic) {
        if (currentMusicTrack != null &&
            showRestoredMusicMiniPlayer != null &&
            !hidesRestoredMusic &&
            musicPlayerSheetState.isDismissed
        ) {
            musicPlayerSheetState.collapse()
        } else if (currentMusicTrack == null) {
            musicPlayerSheetState.dismiss()
        }
    }

    LaunchedEffect(hidesRestoredMusic) {
        if (hidesRestoredMusic && !musicPlayerSheetState.isExpanded) {
            musicPlayerSheetState.dismiss()
        }
    }

    LaunchedEffect(openMusicPlayerRequest, currentMusicTrack?.videoId) {
        if (openMusicPlayerRequest > handledMusicPlayerRequest && currentMusicTrack != null) {
            handledMusicPlayerRequest = openMusicPlayerRequest
            if (playerVisible()) {
                collapseVideoPlayer()
            }
            musicPlayerSheetState.expand()
        }
    }
}
