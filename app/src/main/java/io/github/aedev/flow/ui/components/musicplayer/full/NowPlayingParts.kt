package io.github.aedev.flow.ui.components.musicplayer.full

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.MusicPlayerTitleAlign
import io.github.aedev.flow.player.RepeatMode
import io.github.aedev.flow.ui.components.musicplayer.controls.PlayerMainActionButtons
import io.github.aedev.flow.ui.components.musicplayer.controls.PlayerSecondaryActions
import io.github.aedev.flow.ui.components.shared.LocalMarqueeEnabled
import io.github.aedev.flow.ui.components.shared.TextLineSkeleton

internal val PlayerHorizontalPadding = 28.dp

/**
 * The pieces of the now-playing surface. Each layout decides where they go; the pieces never know
 * which layout they are in. Every slot takes the modifier the layout sizes and places it with.
 */
@Immutable
internal class NowPlayingSlots(
    val topBar: @Composable (Modifier) -> Unit,
    val artwork: @Composable (Modifier) -> Unit,
    val header: @Composable (Modifier) -> Unit,
    val progress: @Composable (Modifier) -> Unit,
    val controls: @Composable (Modifier) -> Unit,
    val actions: @Composable (Modifier) -> Unit,
)

/** The cover with its elevation; under the immersive background the full-bleed art is the cover. */
@Composable
internal fun PlayerArtworkFrame(
    immersive: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .then(
                    if (immersive) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = if (isPlaying) 24.dp else 8.dp,
                            shape = RoundedCornerShape(8.dp),
                        )
                    },
                ).clip(RoundedCornerShape(8.dp)),
    ) {
        content()
    }
}

@Composable
internal fun PlayerTrackHeader(
    title: String,
    artist: String,
    onArtistClick: () -> Unit,
    animateTrackText: Boolean,
    showLibraryActions: Boolean,
    isLiked: Boolean,
    isDownloaded: Boolean,
    onLikeClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onAddToPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    titleAlign: MusicPlayerTitleAlign = MusicPlayerTitleAlign.START,
) {
    val actions: @Composable () -> Unit = {
        PlayerMainActionButtons(
            isLiked = isLiked,
            isDownloaded = isDownloaded,
            onLikeClick = onLikeClick,
            onDownloadClick = onDownloadClick,
            onAddToPlaylist = onAddToPlaylist,
        )
    }
    if (titleAlign == MusicPlayerTitleAlign.CENTER) {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TrackTitleText(
                title = title,
                artist = artist,
                onArtistClick = onArtistClick,
                animateTrackText = animateTrackText,
                centered = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (showLibraryActions) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) { actions() }
            }
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackTitleText(
                title = title,
                artist = artist,
                onArtistClick = onArtistClick,
                animateTrackText = animateTrackText,
                centered = false,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            if (showLibraryActions) {
                Spacer(modifier = Modifier.width(12.dp))
                actions()
            }
        }
    }
}

@Composable
private fun TrackTitleText(
    title: String,
    artist: String,
    onArtistClick: () -> Unit,
    animateTrackText: Boolean,
    centered: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    val textModifier: Modifier = if (centered) Modifier.fillMaxWidth() else Modifier
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = title,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "title",
        ) { value ->
            // An empty title is still coming: a bone as tall as the line, so nothing moves when it lands.
            if (value.isEmpty()) {
                TextLineSkeleton(style = MaterialTheme.typography.titleLarge, widthFraction = TITLE_SKELETON_WIDTH)
                return@AnimatedContent
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
                modifier = textModifier.trackTextMarquee(animateTrackText),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        AnimatedContent(
            targetState = artist,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "artist",
        ) { value ->
            if (value.isEmpty()) {
                TextLineSkeleton(style = MaterialTheme.typography.bodyLarge, widthFraction = ARTIST_SKELETON_WIDTH)
                return@AnimatedContent
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
                modifier = textModifier.clickable(onClick = onArtistClick).trackTextMarquee(animateTrackText),
            )
        }
    }
}

/** Keeps looping so a long name can be read in full. The caller stops it whenever nobody can see it. */
@Composable
private fun Modifier.trackTextMarquee(enabled: Boolean): Modifier =
    if (enabled && LocalMarqueeEnabled.current) {
        basicMarquee(
            iterations = Int.MAX_VALUE,
            repeatDelayMillis = 10_000,
            initialDelayMillis = 3000,
            velocity = 30.dp,
        )
    } else {
        this
    }

@Composable
internal fun PlayerActionRow(
    lyricsActive: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onLyricsClick: () -> Unit,
    onShuffleClick: () -> Unit,
    onRepeatClick: () -> Unit,
    onQueueClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    queueActive: Boolean = false,
    sleepTimerActive: Boolean = false,
    onSleepTimerClick: (() -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerSecondaryActions(
            lyricsActive = lyricsActive,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            onLyricsClick = onLyricsClick,
            onShuffleClick = onShuffleClick,
            onRepeatClick = onRepeatClick,
            onQueueClick = onQueueClick,
            modifier = Modifier.weight(1f),
            queueActive = queueActive,
            sleepTimerActive = sleepTimerActive,
            onSleepTimerClick = onSleepTimerClick,
        )
        FilledTonalIconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(42.dp),
            shape = CircleShape,
            colors =
                IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = colorScheme.secondaryContainer,
                    contentColor = colorScheme.onSecondaryContainer,
                ),
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = stringResource(R.string.more_options),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

private const val TITLE_SKELETON_WIDTH = 0.7f
private const val ARTIST_SKELETON_WIDTH = 0.4f
