package io.github.aedev.flow.ui.screens.library

import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.music.model.MusicTrack

/** What a long-press on a music row in the ALL list opens, if anything. */
internal sealed interface LocalMusicLongPressTarget {
    /** A device file: its file menu (delete, hide, share). */
    data class DeviceFile(
        val item: LocalMediaItem,
    ) : LocalMusicLongPressTarget

    /** A Flow download: the song's quick-actions sheet, like everywhere else a song is listed. */
    data class SongSheet(
        val track: MusicTrack,
    ) : LocalMusicLongPressTarget

    /** Nothing: selection mode owns the press stream, so long-press does nothing. */
    data object None : LocalMusicLongPressTarget
}

/**
 * The long-press target for a music row: the device file's menu for a file entry, the song sheet
 * for a download entry, and nothing while selection mode is active.
 */
internal fun localMusicLongPressTarget(
    entry: LocalMusicEntry,
    selectionActive: Boolean,
): LocalMusicLongPressTarget =
    when {
        selectionActive -> LocalMusicLongPressTarget.None
        entry.localItem != null -> LocalMusicLongPressTarget.DeviceFile(entry.localItem)
        else -> LocalMusicLongPressTarget.SongSheet(entry.track)
    }
