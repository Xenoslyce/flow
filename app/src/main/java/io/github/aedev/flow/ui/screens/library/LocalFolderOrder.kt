package io.github.aedev.flow.ui.screens.library

/**
 * Fork: a music folder lists and plays in track order, as Poweramp does, until the viewer picks a
 * sort of their own. Videos and the All view keep upstream's newest-first default.
 */
internal fun LocalFilters.forFolder(musicFolder: Boolean): LocalFilters {
    if (!musicFolder || sortPicked) return this
    return copy(sort = LocalSort.TRACK)
}

/** The sort the chip shows as unchanged. */
internal fun defaultSortFor(musicFolder: Boolean): LocalSort = if (musicFolder) LocalSort.TRACK else LocalSort.DATE_ADDED
