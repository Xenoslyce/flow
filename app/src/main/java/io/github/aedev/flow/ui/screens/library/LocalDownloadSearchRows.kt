package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader

/**
 * The Flow downloads a music search matched, under their own header with Shuffle and Play all,
 * as the Downloads list draws them. A row plays the matched downloads from itself, by the ids
 * they were downloaded under (ULTRA-020).
 */
internal fun LazyGridScope.downloadSearchItems(
    downloads: List<LocalMusicEntry>,
    actions: LocalLibraryActions,
) {
    if (downloads.isEmpty()) return
    item(key = "search_downloads_header", span = { GridItemSpan(maxLineSpan) }, contentType = "search_downloads_header") {
        FlowSectionHeader(stringResource(R.string.local_view_downloads))
    }
    item(key = "search_downloads_play_all", span = { GridItemSpan(maxLineSpan) }, contentType = "search_downloads_play_all") {
        PlayAllCountRow(
            count = downloads.size,
            onShuffle = { actions.onPlayDownloads(downloads, shuffleStartIndex(downloads.size), true) },
            onPlayAll = { actions.onPlayDownloads(downloads, 0, false) },
        )
    }
    itemsIndexed(
        downloads,
        key = { _, entry -> "search_download_${entry.id}" },
        contentType = { _, _ -> "music" },
    ) { index, entry ->
        LocalMusicRow(
            entry = entry,
            selectionMode = false,
            selected = false,
            onClick = { actions.onPlayDownloads(downloads, index, false) },
            onLongClick = { actions.onLongClickDownload(entry) },
            onToggleLike = { actions.onToggleLike(entry.id) },
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}
