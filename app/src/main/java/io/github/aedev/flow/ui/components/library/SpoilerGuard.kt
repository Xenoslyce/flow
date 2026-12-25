package io.github.aedev.flow.ui.components.library

import io.github.aedev.flow.data.local.dao.WatchProgress
import io.github.aedev.flow.data.local.isImportedWatch

/** Whether a history row shows the viewer has already seen this video's title and artwork. */
internal fun watchProgressHasSeen(row: WatchProgress?): Boolean =
    row != null && (row.position > 0L || isImportedWatch(row.position, row.duration))

/** Mask unstarted videos when "Hide spoilers" is on. */
internal fun shouldHideSpoiler(
    hideSpoilersEnabled: Boolean,
    row: WatchProgress?,
): Boolean = hideSpoilersEnabled && !watchProgressHasSeen(row)
