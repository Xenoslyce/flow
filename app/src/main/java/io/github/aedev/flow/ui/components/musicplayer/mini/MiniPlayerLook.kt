package io.github.aedev.flow.ui.components.musicplayer.mini

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.aedev.flow.data.local.AppearanceDefaults
import io.github.aedev.flow.data.local.CoverShape
import io.github.aedev.flow.data.local.DefaultCoverShapes
import io.github.aedev.flow.data.local.DefaultMiniBarButtons
import io.github.aedev.flow.data.local.MiniBarBackground
import io.github.aedev.flow.data.local.MiniBarButton
import io.github.aedev.flow.data.local.MiniBarProgress
import io.github.aedev.flow.data.local.MiniCoverMotion
import io.github.aedev.flow.data.local.MiniCoverShape
import io.github.aedev.flow.data.local.MiniCoverTap
import io.github.aedev.flow.data.local.MiniLongPress
import io.github.aedev.flow.data.local.PlayerPreferences

/** How the music mini player looks, as chosen in Appearance › Player. */
@Immutable
internal data class MiniPlayerLook(
    val coverShape: MiniCoverShape = MiniCoverShape.CIRCLE,
    val coverMotion: MiniCoverMotion = MiniCoverMotion.ON_PLAY,
    val coverShapes: List<CoverShape> = DefaultCoverShapes,
    val pausedShape: CoverShape? = CoverShape.CIRCLE,
    val barProgress: MiniBarProgress = MiniBarProgress.NONE,
    val coverRing: Boolean = true,
    val buttons: List<MiniBarButton> = DefaultMiniBarButtons,
    val coverTap: MiniCoverTap = MiniCoverTap.OPEN,
    val longPress: MiniLongPress = MiniLongPress.NOTHING,
    val background: MiniBarBackground = AppearanceDefaults.miniBarBackground,
) {
    companion object {
        /** Today's bar, for hosts with no choices of their own, such as TV. */
        val Plain = MiniPlayerLook()
    }
}

/** The user's mini player look, read once per host. */
@Composable
internal fun rememberMiniPlayerLook(): MiniPlayerLook {
    val context = LocalContext.current
    val preferences = remember(context) { PlayerPreferences(context) }
    val coverShape by preferences.miniCoverShape.collectAsState(initial = MiniCoverShape.MORPHING)
    val coverMotion by preferences.miniCoverMotion.collectAsState(initial = MiniCoverMotion.ON_PLAY)
    val coverShapes by preferences.miniCoverShapes.collectAsState(initial = DefaultCoverShapes)
    val pausedShape by preferences.miniCoverPausedShape.collectAsState(initial = CoverShape.CIRCLE)
    val barProgress by preferences.miniBarProgress.collectAsState(initial = MiniBarProgress.NONE)
    val coverRing by preferences.miniCoverRing.collectAsState(initial = true)
    val buttons by preferences.miniBarButtons.collectAsState(initial = DefaultMiniBarButtons)
    val coverTap by preferences.miniCoverTap.collectAsState(initial = MiniCoverTap.OPEN)
    val longPress by preferences.miniLongPress.collectAsState(initial = MiniLongPress.NOTHING)
    val background by preferences.miniBarBackground.collectAsState(initial = AppearanceDefaults.miniBarBackground)
    return remember(coverShape, coverMotion, coverShapes, pausedShape, barProgress, coverRing, buttons, coverTap, longPress, background) {
        MiniPlayerLook(coverShape, coverMotion, coverShapes, pausedShape, barProgress, coverRing, buttons, coverTap, longPress, background)
    }
}

/**
 * The shape a track's cover wears while it plays, and the one it rests in while paused. This is the
 * one place it resolves: the full player, the mini player and the lock screen all read it, with Flow
 * Next on or off (OMEGA 3.7, 7.5). The paused shape counts only when the cover morphs on play; with
 * no paused shape chosen, the cover keeps its own.
 */
@Immutable
internal data class TrackCoverShape(
    val playing: CoverShape,
    val paused: CoverShape,
)

internal fun MiniPlayerLook.trackCoverShape(trackId: String): TrackCoverShape {
    if (coverShape == MiniCoverShape.CIRCLE) return TrackCoverShape(CoverShape.CIRCLE, CoverShape.CIRCLE)
    if (coverShape == MiniCoverShape.CLASSIC) return TrackCoverShape(CoverShape.CLASSIC, CoverShape.CLASSIC)
    val own = trackCoverShapes(trackId, coverShapes.ifEmpty { DefaultCoverShapes }).first
    val paused = if (coverMotion == MiniCoverMotion.ON_PLAY) pausedShape ?: own else own
    return TrackCoverShape(own, paused)
}

/**
 * The one shape a grid of covers wears, from the same setting: no tile and no type gets its own
 * (OMEGA 3.7, 7.14). A morphing look lends the grid the first of the user's shapes.
 */
internal val MiniPlayerLook.gridCoverShape: CoverShape
    get() =
        when (coverShape) {
            MiniCoverShape.MORPHING -> coverShapes.firstOrNull() ?: CoverShape.CIRCLE
            MiniCoverShape.CIRCLE -> CoverShape.CIRCLE
            MiniCoverShape.CLASSIC -> CoverShape.CLASSIC
        }

/** The cover's motion as drawn: a classic cover never turns or morphs, whatever motion is stored. */
internal val MiniPlayerLook.drawnCoverMotion: MiniCoverMotion
    get() = if (coverShape == MiniCoverShape.CLASSIC) MiniCoverMotion.STILL else coverMotion
