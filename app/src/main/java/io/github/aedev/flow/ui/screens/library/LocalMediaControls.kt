package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowSortChip

private val LOCAL_MUSIC_HIERARCHY = listOf(LocalView.ARTISTS, LocalView.ALBUMS, LocalView.GENRES)

/**
 * The chips under the search field: All or Folders, then sort and the filters that apply to this
 * tab. Video-only filters (quality, orientation, unwatched) are left out on the Music tab.
 */
@Composable
internal fun LocalMediaFilterBar(
    isVideos: Boolean,
    view: LocalView,
    filters: LocalFilters,
    onViewChange: (LocalView) -> Unit,
    onFiltersChange: ((LocalFilters) -> LocalFilters) -> Unit,
    modifier: Modifier = Modifier,
    defaultSort: LocalSort = LocalSort.DATE_ADDED,
    musicSource: LocalMusicSource = LocalMusicSource.DEVICE,
    onMusicSourceChange: (LocalMusicSource) -> Unit = {},
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!isVideos) {
            LocalMusicSource.entries.forEach { source ->
                item(key = "source_${source.name}") {
                    FlowFilterChip(
                        stringResource(
                            when (source) {
                                LocalMusicSource.DEVICE -> R.string.local_view_device
                                LocalMusicSource.DOWNLOADS -> R.string.local_view_downloads
                                LocalMusicSource.MIXED -> R.string.local_view_mixed
                            },
                        ),
                        selected = musicSource == source,
                        onClick = { onMusicSourceChange(source) },
                    )
                }
            }
        }
        if (isVideos || musicSource == LocalMusicSource.DEVICE) {
            item(key = "all") {
                FlowFilterChip(
                    stringResource(if (isVideos) R.string.local_view_all else R.string.local_view_songs),
                    selected = view == LocalView.ALL,
                    onClick = { onViewChange(LocalView.ALL) },
                )
            }
            if (!isVideos) {
                LocalView.entries.filter { it in LOCAL_MUSIC_HIERARCHY }.forEach { target ->
                    item(key = "view_${target.name}") {
                        FlowFilterChip(
                            stringResource(
                                when (target) {
                                    LocalView.ARTISTS -> R.string.local_view_artists
                                    LocalView.ALBUMS -> R.string.local_view_albums
                                    else -> R.string.local_view_genres
                                },
                            ),
                            selected = view == target,
                            onClick = { onViewChange(target) },
                        )
                    }
                }
            }
            item(key = "folders") {
                FlowFilterChip(
                    stringResource(R.string.local_view_folders),
                    selected = view == LocalView.FOLDERS,
                    onClick = { onViewChange(LocalView.FOLDERS) },
                )
            }
        }
        item(key = "sort") {
            FlowSortChip(
                options = if (isVideos) LocalSort.entries - LocalSort.TRACK else LocalSort.entries,
                selected = filters.sort,
                default = defaultSort,
                label = { stringResource(it.labelRes) },
                onSelected = { sort -> onFiltersChange { it.copy(sort = sort, sortPicked = true) } },
            )
        }
        item(key = "length") {
            FlowSortChip(
                options = LengthFilter.entries,
                selected = filters.length,
                default = LengthFilter.ANY,
                label = { stringResource(it.labelRes) },
                onSelected = { length -> onFiltersChange { it.copy(length = length) } },
            )
        }
        if (isVideos) {
            item(key = "quality") {
                FlowSortChip(
                    options = QualityFilter.entries,
                    selected = filters.quality,
                    default = QualityFilter.ANY,
                    label = { stringResource(it.labelRes) },
                    onSelected = { quality -> onFiltersChange { it.copy(quality = quality) } },
                )
            }
            item(key = "unwatched") {
                FlowFilterChip(
                    stringResource(R.string.local_filter_unwatched),
                    selected = filters.unwatchedOnly,
                    onClick = { onFiltersChange { it.copy(unwatchedOnly = !it.unwatchedOnly) } },
                )
            }
            item(key = "portrait") {
                FlowFilterChip(
                    stringResource(R.string.local_filter_portrait),
                    selected = filters.portraitOnly,
                    onClick = { onFiltersChange { it.copy(portraitOnly = !it.portraitOnly) } },
                )
            }
        }
    }
}
