@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.innertube.models.RadioBuilder
import io.github.aedev.flow.innertube.models.RadioChipGroup
import io.github.aedev.flow.innertube.models.RadioChipIcon
import io.github.aedev.flow.innertube.models.RadioSeed
import io.github.aedev.flow.innertube.models.RadioSeedKind
import io.github.aedev.flow.innertube.models.RadioTuningSection
import io.github.aedev.flow.innertube.models.RadioTuningStyle
import io.github.aedev.flow.ui.components.musicplayer.mini.coverPolygon
import io.github.aedev.flow.ui.components.musicplayer.mini.gridCoverShape
import io.github.aedev.flow.ui.components.musicplayer.mini.rememberMiniPlayerLook
import io.github.aedev.flow.ui.components.shared.FlowConnectedToggleGroup
import io.github.aedev.flow.ui.components.shared.FlowSearchField
import io.github.aedev.flow.ui.components.shared.FlowToggleOption

/**
 * The seed grid: one scroller holding the count, the search field and the kind pill as items, one
 * kind of tile at a time, every tile in the one shape the cover setting resolves (OMEGA 7.14).
 */
@Composable
internal fun SeedContent(
    seeds: List<RadioSeed>,
    kinds: List<RadioSeedKind>,
    kind: RadioSeedKind?,
    query: String,
    selectedSeeds: Set<String>,
    onKind: (RadioSeedKind) -> Unit,
    onQueryChange: (String) -> Unit,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val look = rememberMiniPlayerLook()
    val shape = remember(look) { look.gridCoverShape.coverPolygon().toShape() }
    val full = Modifier.fillMaxWidth()
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "radio_header", span = { GridItemSpan(maxLineSpan) }, contentType = "radio_header") {
            Column(full, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.music_radio_builder_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(full, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.music_radio_builder_selected, selectedSeeds.size, MAX_RADIO_SEEDS),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClear, enabled = selectedSeeds.isNotEmpty()) {
                        Text(stringResource(R.string.clear_all))
                    }
                }
            }
        }
        item(key = "radio_search", span = { GridItemSpan(maxLineSpan) }, contentType = "radio_search") {
            FlowSearchField(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.music_radio_builder_search),
                onClear = { onQueryChange("") },
            )
        }
        if (kinds.size > 1) {
            item(key = "radio_kinds", span = { GridItemSpan(maxLineSpan) }, contentType = "radio_kinds") {
                FlowConnectedToggleGroup(
                    options = kinds.map { FlowToggleOption(it, stringResource(it.label())) },
                    selected = kind ?: kinds.first(),
                    onSelected = onKind,
                )
            }
        }
        if (seeds.isEmpty()) {
            item(key = "radio_none", span = { GridItemSpan(maxLineSpan) }, contentType = "radio_none") {
                Text(
                    text = stringResource(R.string.no_results_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(seeds, key = { it.token }, contentType = { "radio_seed" }) { seed ->
            val selected = seed.token in selectedSeeds
            SeedTile(
                seed = seed,
                shape = shape,
                selected = selected,
                enabled = selected || selectedSeeds.size < MAX_RADIO_SEEDS,
                onClick = { onToggle(seed.token) },
            )
        }
    }
}

private fun RadioSeedKind.label(): Int =
    when (this) {
        RadioSeedKind.ARTIST -> R.string.filter_artists
        RadioSeedKind.SONG -> R.string.filter_songs
        RadioSeedKind.GENRE -> R.string.music_radio_builder_genres
    }

@Composable
private fun SeedTile(
    seed: RadioSeed,
    shape: Shape,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .then(
                            if (selected) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                            } else {
                                Modifier
                            },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                if (seed.thumbnail != null) {
                    AsyncImage(
                        model = seed.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector =
                            if (seed.kind == RadioSeedKind.ARTIST) Icons.Rounded.Person else Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            if (selected) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(4.dp),
                    )
                }
            }
        }
        Text(
            text = seed.title,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun TuningContent(
    builder: RadioBuilder,
    selectedChips: Map<Int, String>,
    onPick: (Int, String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var groupIndex = 0
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text(
            text = builder.tuningTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.music_radio_builder_tune),
            style = MaterialTheme.typography.titleLarge,
        )
        builder.sections.forEach { section ->
            val start = groupIndex
            groupIndex += section.groups.size
            TuningSection(
                section = section,
                selectedChips = selectedChips,
                firstGroupIndex = start,
                onPick = onPick,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TuningSection(
    section: RadioTuningSection,
    selectedChips: Map<Int, String>,
    firstGroupIndex: Int,
    onPick: (Int, String, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleMedium,
        )
        section.groups.forEachIndexed { localIndex, group ->
            val index = firstGroupIndex + localIndex
            TuningGroup(
                group = group,
                style = section.style,
                selected = selectedChips[index],
                onPick = { chipId -> onPick(index, chipId, group.required) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TuningGroup(
    group: RadioChipGroup,
    style: RadioTuningStyle,
    selected: String?,
    onPick: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        group.chips.forEach { chip ->
            val isSelected = selected == chip.id
            val icon = chip.icon.imageVector()
            if (style == RadioTuningStyle.CIRCLES) {
                CircleChip(
                    label = chip.label,
                    icon = icon,
                    selected = isSelected,
                    onClick = { onPick(chip.id) },
                )
            } else {
                FilterChip(
                    selected = isSelected,
                    onClick = { onPick(chip.id) },
                    label = { Text(chip.label) },
                    leadingIcon =
                        icon?.let {
                            {
                                Icon(
                                    imageVector = it,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun CircleChip(
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.width(78.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ).border(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            icon?.let {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun RadioChipIcon?.imageVector(): ImageVector? =
    when (this) {
        RadioChipIcon.FAMILIAR -> Icons.Rounded.Person
        RadioChipIcon.BLEND -> Icons.Rounded.GraphicEq
        RadioChipIcon.DISCOVER -> Icons.Rounded.Search
        null -> null
    }
