@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.components.musicplayer.full

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.CoverShape
import io.github.aedev.flow.data.local.MiniCoverMotion
import io.github.aedev.flow.data.local.MiniCoverShape
import io.github.aedev.flow.ui.components.musicplayer.mini.ArtworkMorphSpec
import io.github.aedev.flow.ui.components.musicplayer.mini.coverClip
import io.github.aedev.flow.ui.components.musicplayer.mini.coverShapeLabel
import io.github.aedev.flow.ui.components.musicplayer.mini.filledPolygon
import io.github.aedev.flow.ui.components.settings.SettingsPreviewSheet
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowRowGroup
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.FlowSheetHeader
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import io.github.aedev.flow.ui.components.shared.rememberFlowSheetState
import io.github.aedev.flow.ui.screens.settings.appearance.player.CoverShapeSheet
import io.github.aedev.flow.ui.screens.settings.appearance.player.PlayerAppearanceViewModel

private val PreviewSize = 72.dp
private val SheetHorizontalPadding = 16.dp
private val SheetBottomPadding = 24.dp

/**
 * The artwork controls, reachable from the cover's long press and the player menu. It edits the
 * stored cover motion, cover shape and ring settings, so the full player, the mini player and the
 * media notification all read the same values and change without a restart.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ArtworkSettingsSheet(
    artworkUrl: String?,
    onDismiss: () -> Unit,
    viewModel: PlayerAppearanceViewModel = hiltViewModel(),
) {
    val coverShape by viewModel.miniCoverShape.collectAsStateWithLifecycle()
    val coverMotion by viewModel.miniCoverMotion.collectAsStateWithLifecycle()
    val coverShapes by viewModel.miniCoverShapes.collectAsStateWithLifecycle()
    val pausedShape by viewModel.miniCoverPausedShape.collectAsStateWithLifecycle()
    val coverRing by viewModel.miniCoverRing.collectAsStateWithLifecycle()
    var pickShape by rememberSaveable { mutableStateOf(false) }
    var pickMotion by rememberSaveable { mutableStateOf(false) }

    val activeShape =
        when (coverShape) {
            MiniCoverShape.MORPHING -> coverShapes.firstOrNull() ?: CoverShape.CIRCLE
            MiniCoverShape.CIRCLE -> CoverShape.CIRCLE
            MiniCoverShape.CLASSIC -> CoverShape.CLASSIC
        }
    val classic = coverShape == MiniCoverShape.CLASSIC
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberFlowSheetState(),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        FlowSheetHeader(
            title = stringResource(R.string.artwork_sheet_title),
            onClose = onDismiss,
            showDragHandle = false,
        )
        Column(Modifier.padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + SheetBottomPadding)) {
            FlowSectionHeader(stringResource(R.string.artwork_sheet_shape_section))
            FlowRowGroup {
                FlowNavRow(
                    title = stringResource(R.string.artwork_sheet_shape_title),
                    supportingText = stringResource(R.string.artwork_sheet_shape_summary),
                    trailingText = stringResource(coverShapeLabel(activeShape)),
                    onClick = { pickShape = true },
                    shape = flowRowGroupShape(index = 0, count = 1),
                )
            }
            FlowSectionHeader(stringResource(R.string.artwork_sheet_motion_section))
            FlowRowGroup {
                // A classic cover never moves, so its motion row would change nothing.
                val rows = if (classic) 1 else 2
                if (!classic) {
                    FlowNavRow(
                        title = stringResource(R.string.artwork_sheet_motion_title),
                        supportingText = stringResource(artworkMotionDescription(coverMotion)),
                        trailingText = stringResource(artworkMotionLabel(coverMotion)),
                        onClick = { pickMotion = true },
                        shape = flowRowGroupShape(index = 0, count = rows),
                    )
                }
                FlowSwitchRow(
                    title = stringResource(R.string.artwork_sheet_ring_title),
                    supportingText = stringResource(R.string.artwork_sheet_ring_summary),
                    checked = coverRing,
                    onCheckedChange = viewModel::setMiniCoverRing,
                    shape = flowRowGroupShape(index = rows - 1, count = rows),
                )
            }
        }
    }

    if (pickShape) {
        CoverShapeSheet(
            title = stringResource(R.string.artwork_sheet_shape_title),
            subtitle = stringResource(R.string.artwork_sheet_shape_subtitle),
            selected = setOf(activeShape),
            multiple = false,
            onPick = { picked ->
                when (picked) {
                    null -> {}

                    CoverShape.CIRCLE -> {
                        viewModel.setMiniCoverShape(MiniCoverShape.CIRCLE)
                    }

                    CoverShape.CLASSIC -> {
                        viewModel.setMiniCoverShape(MiniCoverShape.CLASSIC)
                    }

                    else -> {
                        viewModel.setMiniCoverShapes(listOf(picked))
                        viewModel.setMiniCoverShape(MiniCoverShape.MORPHING)
                    }
                }
            },
            onDismiss = { pickShape = false },
            preview = { shape -> ArtworkShapePreview(artworkUrl = artworkUrl, shape = shape, size = null) },
        )
    }

    if (pickMotion) {
        SettingsPreviewSheet(
            title = stringResource(R.string.artwork_sheet_motion_title),
            subtitle = stringResource(R.string.artwork_sheet_motion_subtitle),
            options = MiniCoverMotion.entries,
            selected = coverMotion,
            label = { stringResource(artworkMotionLabel(it)) },
            description = { stringResource(artworkMotionDescription(it)) },
            onSelect = viewModel::setMiniCoverMotion,
            onDismiss = { pickMotion = false },
            preview = { motion -> ArtworkMotionPreview(artworkUrl, motion, activeShape, pausedShape) },
        )
    }
}

/** The album art cut out in [shape], the live preview shared by the sheet and its shape picker. */
@Composable
private fun ArtworkShapePreview(
    artworkUrl: String?,
    shape: CoverShape,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp? = PreviewSize,
) {
    val clip = shape.filledPolygon().toShape()
    Box(
        modifier =
            modifier
                .then(if (size == null) Modifier else Modifier.size(size))
                .clip(clip),
    ) {
        AsyncImage(
            model = artworkUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

/** The artwork morphing once from the paused shape to the track's shape, at the player's own spec. */
@Composable
private fun ArtworkMotionPreview(
    artworkUrl: String?,
    motion: MiniCoverMotion,
    shape: CoverShape,
    pausedShape: CoverShape?,
    modifier: Modifier = Modifier,
) {
    // No paused shape means the cover keeps its own, as the player does (OMEGA 7.5).
    val from = remember(pausedShape, shape) { (pausedShape ?: shape).filledPolygon() }
    val to = remember(shape) { shape.filledPolygon() }
    val morph = remember(from, to) { Morph(from, to) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(motion) {
        if (motion == MiniCoverMotion.STILL) {
            progress.snapTo(1f)
        } else {
            // Always maps to one settle here; the preview must not add a frame-clock loop.
            progress.snapTo(0f)
            progress.animateTo(1f, ArtworkMorphSpec)
        }
    }
    Box(
        modifier =
            modifier
                .size(PreviewSize)
                .coverClip(morph) { progress.value },
    ) {
        AsyncImage(
            model = artworkUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

internal fun artworkMotionLabel(motion: MiniCoverMotion): Int =
    when (motion) {
        MiniCoverMotion.ON_PLAY -> R.string.artwork_motion_on_play
        MiniCoverMotion.ALWAYS -> R.string.artwork_motion_always
        MiniCoverMotion.STILL -> R.string.artwork_motion_still
    }

internal fun artworkMotionDescription(motion: MiniCoverMotion): Int =
    when (motion) {
        MiniCoverMotion.ON_PLAY -> R.string.artwork_motion_on_play_summary
        MiniCoverMotion.ALWAYS -> R.string.artwork_motion_always_summary
        MiniCoverMotion.STILL -> R.string.artwork_motion_still_summary
    }
