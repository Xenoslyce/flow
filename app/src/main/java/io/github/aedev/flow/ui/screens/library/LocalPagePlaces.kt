package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/**
 * Fork: the library draws every list (folders, an open folder, each view, a detail page) in one grid, so each page
 * keeps its own place: a page opens at the top or where it was left, and back returns to the row it was opened from.
 */
@Composable
internal fun KeepPagePlaces(
    gridState: LazyGridState,
    selection: LocalMediaSelection,
) {
    val page =
        with(selection) { listOf(kind, view, openFolderId, openArtistKey, openAlbumKey, openGenreKey).joinToString("|") }
    val places = remember { HashMap<String, Pair<Int, Int>>() }
    val shown = remember { arrayOf(page) }
    LaunchedEffect(page) {
        if (page == shown[0]) return@LaunchedEffect
        places[shown[0]] = gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        shown[0] = page
        val (index, offset) = places[page] ?: (0 to 0)
        gridState.scrollToItem(index, offset)
    }
}
