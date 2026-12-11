package io.github.aedev.flow.data.music.pages

import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind

/**
 * Fork: an artist or album page that is not YouTube Music's: one built from the device library, or
 * read from SoundCloud or Bandcamp. Its id opens on the same artist and album routes YouTube's pages
 * use, so the pages look the same wherever a song came from. No YouTube channel or browse id starts
 * with [PREFIX], and nothing stores these ids: they live only in a route and on a page.
 */
sealed interface SourcePage {
    /** The page's id, as the artist or album route carries it. */
    val id: String

    /** Built from the device library, so it has no page on the web to share. */
    val onDevice: Boolean get() = this is DeviceArtist || this is DeviceAlbum || this is DeviceSongs

    /** An artist of the device library, by the key the library files them under. */
    data class DeviceArtist(
        val key: String,
    ) : SourcePage {
        override val id = "${PREFIX}device-artist:$key"
    }

    /** An album of the device library, by its key. */
    data class DeviceAlbum(
        val key: String,
    ) : SourcePage {
        override val id = "${PREFIX}device-album:$key"
    }

    /** Every song a device artist has, as one list: the artist page's See all. */
    data class DeviceSongs(
        val artistKey: String,
    ) : SourcePage {
        override val id = "${PREFIX}device-songs:$artistKey"
    }

    /** A Bandcamp artist or label, by its band id. */
    data class BandcampArtist(
        val bandId: Long,
    ) : SourcePage {
        override val id = "${PREFIX}bandcamp-artist:$bandId"
    }

    /** A Bandcamp album, or a track released on its own when [isAlbum] is false. */
    data class BandcampRelease(
        val bandId: Long,
        val itemId: Long,
        val isAlbum: Boolean,
    ) : SourcePage {
        override val id = "${PREFIX}bandcamp-release:${bandId}_${itemId}_${if (isAlbum) "a" else "t"}"
    }

    /** The release a Bandcamp song is on, worked out from the song when the page opens. */
    data class BandcampSongRelease(
        val songId: String,
    ) : SourcePage {
        override val id = "${PREFIX}bandcamp-song-release:$songId"
    }

    /** A SoundCloud account, by its user id or the address of its page. */
    data class SoundCloudArtist(
        val user: String,
    ) : SourcePage {
        override val id = "${PREFIX}soundcloud-artist:$user"
    }

    /** A SoundCloud album or playlist, by its id. */
    data class SoundCloudSet(
        val setId: Long,
    ) : SourcePage {
        override val id = "${PREFIX}soundcloud-set:$setId"
    }

    /** Every upload of a SoundCloud account: the artist page's See all. */
    data class SoundCloudUploads(
        val userId: Long,
    ) : SourcePage {
        override val id = "${PREFIX}soundcloud-uploads:$userId"
    }

    companion object {
        const val PREFIX = "flow:"

        fun isSourcePage(id: String?): Boolean = id?.startsWith(PREFIX) == true

        /** The page [id] names; null for a YouTube id or one this version cannot read. */
        fun parse(id: String?): SourcePage? {
            if (!isSourcePage(id)) return null
            val rest = id.orEmpty().removePrefix(PREFIX)
            val kind = rest.substringBefore(':')
            val value = rest.substringAfter(':', "").takeIf(String::isNotEmpty) ?: return null
            return when (kind) {
                "device-artist" -> {
                    DeviceArtist(value)
                }

                "device-album" -> {
                    DeviceAlbum(value)
                }

                "device-songs" -> {
                    DeviceSongs(value)
                }

                "bandcamp-artist" -> {
                    value.toLongOrNull()?.let(::BandcampArtist)
                }

                "bandcamp-release" -> {
                    bandcampRelease(value)
                }

                "bandcamp-song-release" -> {
                    value
                        .takeIf {
                            ExternalMusicIds.kindOf(
                                it,
                            ) == MusicSourceKind.BANDCAMP
                        }?.let(::BandcampSongRelease)
                }

                "soundcloud-artist" -> {
                    SoundCloudArtist(value)
                }

                "soundcloud-set" -> {
                    value.toLongOrNull()?.let(::SoundCloudSet)
                }

                "soundcloud-uploads" -> {
                    value.toLongOrNull()?.let(::SoundCloudUploads)
                }

                else -> {
                    null
                }
            }
        }

        private fun bandcampRelease(value: String): BandcampRelease? {
            val parts = value.split('_')
            if (parts.size != 3) return null
            val band = parts[0].toLongOrNull() ?: return null
            val item = parts[1].toLongOrNull() ?: return null
            val isAlbum =
                when (parts[2]) {
                    "a" -> true
                    "t" -> false
                    else -> return null
                }
            return BandcampRelease(band, item, isAlbum)
        }
    }
}
