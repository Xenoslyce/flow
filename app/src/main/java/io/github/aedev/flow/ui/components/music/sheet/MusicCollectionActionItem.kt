package io.github.aedev.flow.ui.components.music.sheet

import io.github.aedev.flow.data.music.model.MusicPlaylist
import io.github.aedev.flow.innertube.models.AlbumItem
import io.github.aedev.flow.innertube.models.PlaylistItem
import io.github.aedev.flow.innertube.models.YTItem

data class MusicCollectionActionItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val isAlbum: Boolean = false,
) {
    val shareUrl: String get() = musicCollectionShareUrl(id, isAlbum)
}

/**
 * Whether the collection menu offers the radio tuning dial: every album, YouTube's or a device,
 * SoundCloud or Bandcamp one, whose songs can seed a station. A playlist keeps only its radio.
 */
fun showsCollectionTuningDial(item: MusicCollectionActionItem): Boolean = item.isAlbum

/** The YouTube Music link for an album or playlist id. */
fun musicCollectionShareUrl(
    id: String,
    isAlbum: Boolean,
): String = if (isAlbum) "https://music.youtube.com/browse/$id" else "https://music.youtube.com/playlist?list=$id"

fun MusicPlaylist.toCollectionActionItem(isAlbum: Boolean): MusicCollectionActionItem =
    MusicCollectionActionItem(
        id = id,
        title = title,
        subtitle = author,
        thumbnailUrl = thumbnailUrl,
        isAlbum = isAlbum,
    )

fun YTItem.toCollectionActionItem(): MusicCollectionActionItem? =
    when (this) {
        is AlbumItem -> {
            MusicCollectionActionItem(
                id = id,
                title = title,
                subtitle = artists?.joinToString { it.name }.orEmpty(),
                thumbnailUrl = thumbnail,
                isAlbum = true,
            )
        }

        is PlaylistItem -> {
            MusicCollectionActionItem(
                id = id,
                title = title,
                subtitle = author?.name.orEmpty(),
                thumbnailUrl = thumbnail,
                isAlbum = false,
            )
        }

        else -> {
            null
        }
    }
