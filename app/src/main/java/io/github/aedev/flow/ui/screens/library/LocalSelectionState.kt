package io.github.aedev.flow.ui.screens.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.ui.components.shared.MediaKind

/**
 * The ids still present in the current list. The raw selection keeps stale ids so toggling a
 * row that comes back restores it; counts and actions read this instead of the raw set.
 */
internal fun prunedSelection(
    selected: Set<String>,
    currentIds: Collection<String>,
): Set<String> {
    if (selected.isEmpty()) return emptySet()
    val current = currentIds.toSet()
    return selected.filterTo(LinkedHashSet(selected.size)) { it in current }
}

/** Selected music rows in list order, downloads included. */
internal fun selectedMusicEntries(
    entries: List<LocalMusicEntry>,
    selected: Set<String>,
): List<LocalMusicEntry> = entries.filter { it.id in selected }

/**
 * The device-file subset of a music selection, in list order. Downloads have no device file
 * to share or delete, so they are left out rather than blocking those actions.
 */
internal fun selectedDeviceFiles(
    entries: List<LocalMusicEntry>,
    selected: Set<String>,
): List<LocalMediaItem> = selectedMusicEntries(entries, selected).mapNotNull { it.localItem }

/** Selected video files in list order; every video row is a device file. */
internal fun selectedVideoFiles(
    items: List<LocalMediaItem>,
    selected: Set<String>,
): List<LocalMediaItem> = items.filter { it.mediaId in selected }

/** Ends a selection once its list can't be selected from (a view, a detail page or a music search took its place). */
@Composable
internal fun EndSelectionWhenHidden(
    selectable: Boolean,
    exit: () -> Unit,
) {
    LaunchedEffect(selectable) { if (!selectable) exit() }
}

/**
 * Selection may only be entered where the rows honour it: the ALL list with no artist,
 * album or genre detail open. Music search draws grouped results that ignore selection,
 * so it is excluded too; video search still draws the selectable rows.
 */
internal fun canEnterSelection(
    state: LocalMediaUiState,
    hasAccess: Boolean,
): Boolean {
    if (!hasAccess || state.selection.view != LocalView.ALL) return false
    if (state.openArtist != null || state.openAlbum != null || state.openGenre != null) return false
    val isMusic = state.selection.kind == MediaKind.Music
    if (isMusic &&
        state.selection.filters.query
            .isNotBlank()
    ) {
        return false
    }
    return if (isMusic) state.musicEntries.isNotEmpty() else state.items.isNotEmpty()
}
