package io.github.aedev.flow.ui.components.music.sheet

import io.github.aedev.flow.data.music.model.MusicPlaylist
import io.github.aedev.flow.data.music.pages.SourcePage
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

/** Where a collection's one-tap Start radio must go. */
internal enum class CollectionRadioRoute {
    /** The on-device station, seeded from the collection's first song: a source collection has no YouTube radio. */
    STATION,

    /** YouTube Music's own radio, by playlist id for a playlist or first-song seed for an album. */
    YOUTUBE,
}

/** A device, SoundCloud or Bandcamp collection routes its Start radio to the station; a YouTube one keeps its radio. */
internal fun collectionRadioRoute(item: MusicCollectionActionItem): CollectionRadioRoute =
    if (SourcePage.parse(item.id) != null) CollectionRadioRoute.STATION else CollectionRadioRoute.YOUTUBE

/** The YouTube radio playlist id a collection's Start radio seeds, or null when the song seeds it. */
internal fun collectionRadioPlaylistId(item: MusicCollectionActionItem): String? =
    item.id.takeIf { !item.isAlbum && collectionRadioRoute(item) == CollectionRadioRoute.YOUTUBE }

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
