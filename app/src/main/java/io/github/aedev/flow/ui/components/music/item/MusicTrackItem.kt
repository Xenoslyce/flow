/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.components.music.item

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.aedev.flow.R
import io.github.aedev.flow.data.contentfilter.aislist.AiVerdict
import io.github.aedev.flow.data.images.MusicArtwork
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.music.common.MusicNowPlayingOverlay
import io.github.aedev.flow.ui.components.music.common.TrackFactLine
import io.github.aedev.flow.ui.components.music.common.isTrackPlaying
import io.github.aedev.flow.ui.components.music.common.rememberMusicArtworkColors
import io.github.aedev.flow.ui.components.music.common.rememberTrackFacts
import io.github.aedev.flow.ui.components.music.common.shownArtist
import io.github.aedev.flow.ui.components.music.common.shownTitle
import io.github.aedev.flow.ui.components.shared.DownloadedBadge
import io.github.aedev.flow.ui.components.shared.ExplicitBadge
import io.github.aedev.flow.ui.components.shared.card.rememberAiListVerdict
import io.github.aedev.flow.ui.components.shared.onMenuKey
import io.github.aedev.flow.ui.theme.Dimensions
import io.github.aedev.flow.ui.theme.LocalFlowNextUi
import io.github.aedev.flow.utils.formatDuration
import io.github.aedev.flow.utils.formatViewCount

private const val SUBTITLE_ALPHA = 0.6f
private const val HIGHLIGHT_SUBTITLE_ALPHA = 0.8f
private const val TITLE_SKELETON_WIDTH = 0.7f

/**
 * Row height and artwork size. Comfortable is the default browse density; Compact is for dense
 * lists such as a playlist body, where more rows on screen matters more than artwork size.
 */
enum class MusicItemDensity {
    Comfortable,
    Compact,
}

private val IndexMinWidth = 32.dp

// The widest figure in most typefaces, so a column measured with it fits any number of that length.
private const val INDEX_WIDTH_DIGIT = "8"

private val MusicItemDensity.rowHeight: Dp
    get() = if (this == MusicItemDensity.Comfortable) 72.dp else Dimensions.ListItemHeight

private val MusicItemDensity.thumbnailSize: Dp
    get() = if (this == MusicItemDensity.Comfortable) 56.dp else Dimensions.ListThumbnailSize

private val MusicItemDensity.horizontalPadding: Dp
    get() = if (this == MusicItemDensity.Comfortable) 16.dp else Dimensions.ContentPaddingHorizontal

/**
 * The single row that renders one track anywhere in the app — browse shelves, search results,
 * playlist bodies, queues, chart lanes and download lists.
 *
 * Variants are expressed through the slots rather than through separate composables: [index] or
 * [leadingContent] for anything before the artwork, [thumbnailOverlay] for progress or state drawn
 * on it, [trailingContent] for an extra affordance before the overflow menu. [leadingContent] wins
 * when both it and [index] are supplied. [indexMax] is the largest number the list shows, so every
 * row's number column is sized alike.
 *
 * The playing row keeps its shape and takes its container and text colours from its own artwork,
 * so the highlight is the record's colour rather than the theme's.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MusicTrackItem(
    track: MusicTrack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    density: MusicItemDensity = MusicItemDensity.Comfortable,
    index: Int? = null,
    indexMax: Int? = null,
    shape: Shape = RectangleShape,
    containerColor: Color = Color.Transparent,
    thumbnailWidth: Dp = density.thumbnailSize,
    isPlaying: Boolean = isTrackPlaying(track.videoId),
    isDownloaded: Boolean = false,
    showMenu: Boolean = true,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
    thumbnailOverlay: (@Composable BoxScope.() -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onMenuClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val flowNext = LocalFlowNextUi.current
    val facts = rememberTrackFacts(track)
    val highlight = if (isPlaying && !flowNext) rememberMusicArtworkColors(track.thumbnailUrl) else null
    val artwork =
        remember(context, track.videoId, track.thumbnailUrl) {
            ImageRequest
                .Builder(context)
                .data(MusicArtwork(track.videoId, track.thumbnailUrl))
                .crossfade(true)
                .build()
        }
    val rowColor = highlight?.container ?: if (isPlaying && flowNext) scheme.primary.copy(alpha = 0.10f) else containerColor
    val titleColor = highlight?.onContainer ?: if (flowNext) scheme.onSurface else scheme.onBackground
    val aiWarned = rememberAiListVerdict(track) { it.verdict(track) == AiVerdict.WARN }
    val subtitleColor = highlight?.onContainer?.copy(alpha = HIGHLIGHT_SUBTITLE_ALPHA) ?: scheme.onBackground.copy(alpha = SUBTITLE_ALPHA)
    val accentColor = highlight?.accent ?: if (isPlaying && flowNext) scheme.primary else scheme.onSurfaceVariant

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(density.rowHeight)
                .clip(shape)
                .background(rowColor)
                .then(if (onLongClick != null) Modifier.onMenuKey(onLongClick) else Modifier)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).padding(horizontal = density.horizontalPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leadingContent != null -> {
                leadingContent()
                Spacer(modifier = Modifier.width(8.dp))
            }

            index != null -> {
                val indexStyle = MaterialTheme.typography.titleMediumEmphasized
                Text(
                    text = index.toString(),
                    style = indexStyle,
                    color = accentColor,
                    modifier = Modifier.width(indexColumnWidth(maxOf(index, indexMax ?: index), indexStyle)),
                    textAlign = TextAlign.Center,
                    softWrap = false,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
        }

        Surface(
            shape = MaterialTheme.shapes.small,
            modifier =
                Modifier
                    .width(thumbnailWidth)
                    .height(density.thumbnailSize),
            tonalElevation = 4.dp,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                if (highlight != null) {
                    MusicNowPlayingOverlay(color = highlight.accent)
                }
                thumbnailOverlay?.invoke(this)
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            TrackFactLine(
                text = facts.shownTitle(),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                color = titleColor,
                skeletonWidth = TITLE_SKELETON_WIDTH,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (track.isExplicit == true) {
                    ExplicitBadge()
                }

                if (aiWarned) {
                    Text(
                        text = stringResource(R.string.ai_list_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor,
                        maxLines = 1,
                    )
                }

                TrackFactLine(
                    text = facts.shownArtist()?.let { metadataLine(it, facts.durationSeconds ?: 0, track.views) },
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                )
            }
        }

        if (isDownloaded) {
            DownloadedBadge(modifier = Modifier.padding(start = 8.dp))
        }

        trailingContent?.invoke(this)

        if (showMenu) {
            IconButton(onClick = onMenuClick) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.more_options),
                    tint = if (highlight != null) highlight.onContainer else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun metadataLine(
    artist: String,
    duration: Int,
    views: Long,
): String {
    val suffix =
        when {
            duration > 0 -> formatDuration(duration)
            views > 0 -> formatViewCount(views)
            else -> null
        }
    return if (suffix != null) stringResource(R.string.year_artist_template, artist, suffix) else artist
}

/**
 * The number column's width: wide enough for [largest], so a list past 999 shows 1000 rather than
 * clipping it to 100, and every row of one list lines up because each is sized for the same number.
 */
@Composable
private fun indexColumnWidth(
    largest: Int,
    style: TextStyle,
): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val digits = largest.toString().length
    return remember(digits, style, density) {
        val measured = measurer.measure(INDEX_WIDTH_DIGIT.repeat(digits), style, softWrap = false, maxLines = 1).size.width
        maxOf(IndexMinWidth, with(density) { measured.toDp() })
    }
}
