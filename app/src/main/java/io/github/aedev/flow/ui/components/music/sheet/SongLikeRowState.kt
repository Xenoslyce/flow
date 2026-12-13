package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.runtime.Immutable
import io.github.aedev.flow.R

/** What the song sheet's Like row shows for one song, from that song's own like state. */
@Immutable
internal data class SongLikeRowState(
    val labelRes: Int,
    val liked: Boolean,
)

/** A liked song reads "Unlike"; any other song reads "Like". */
internal fun songLikeRowState(liked: Boolean): SongLikeRowState =
    SongLikeRowState(labelRes = if (liked) R.string.unlike else R.string.action_like, liked = liked)
