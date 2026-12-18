package io.github.aedev.flow.data.music.sources

/** A catalog outside YouTube that Flow plays from with its own small client. */
enum class MusicSourceKind(
    internal val prefix: String,
) {
    SOUNDCLOUD("soundcloud_"),
    BANDCAMP("bandcamp_"),
}

/**
 * Ids for songs from SoundCloud and Bandcamp. Like a device file's id, one never names a YouTube
 * video, so YouTube lookups, sync writes and the music engine skip it; the player streams it from
 * its own source. A Bandcamp id carries the band too, because Bandcamp looks a track up by both.
 */
object ExternalMusicIds {
    /** The scheme of a song's stream before its source resolves it. */
    const val SCHEME = "webmusic"

    fun kindOf(id: String?): MusicSourceKind? = id?.let { MusicSourceKind.entries.firstOrNull { kind -> it.startsWith(kind.prefix) } }

    fun isExternal(id: String?): Boolean = kindOf(id) != null

    /**
     * Whether [id] is an external id whose numeric tail parses exactly as [soundCloudTrackId] and
     * [bandcampIds] parse it. Stricter than [isExternal], for trust boundaries where an id is about
     * to become a fetch: a restored queue row or a saved `webmusic:` address may carry any
     * prefix-shaped string, and only a well-formed one may be played from its source.
     */
    fun isWellFormed(id: String?): Boolean =
        when (kindOf(id)) {
            MusicSourceKind.SOUNDCLOUD -> id?.let { soundCloudTrackId(it) != null } ?: false
            MusicSourceKind.BANDCAMP -> id?.let { bandcampIds(it) != null } ?: false
            null -> false
        }

    fun soundCloud(trackId: Long): String = "${MusicSourceKind.SOUNDCLOUD.prefix}$trackId"

    fun soundCloudTrackId(id: String): Long? =
        id.takeIf { kindOf(it) == MusicSourceKind.SOUNDCLOUD }?.removePrefix(MusicSourceKind.SOUNDCLOUD.prefix)?.toLongOrNull()

    fun bandcamp(
        bandId: Long,
        trackId: Long,
    ): String = "${MusicSourceKind.BANDCAMP.prefix}${bandId}_$trackId"

    /** The band and track of a Bandcamp id, in that order. */
    fun bandcampIds(id: String): Pair<Long, Long>? {
        if (kindOf(id) != MusicSourceKind.BANDCAMP) return null
        val parts = id.removePrefix(MusicSourceKind.BANDCAMP.prefix).split('_')
        val band = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val track = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return if (parts.size == 2) band to track else null
    }

    /** The stream address a song starts as, `webmusic:<id>`; null for any other id. */
    fun streamAddress(id: String): String? = if (isExternal(id)) "$SCHEME:$id" else null

    /** The id inside a [streamAddress]. */
    fun idOfStream(address: String): String? = address.removePrefix("$SCHEME:").takeIf { address.startsWith("$SCHEME:") && isExternal(it) }

    /** Which source a pasted page link belongs to, by its host; null for search text or any other site. */
    fun linkKind(text: String): MusicSourceKind? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return null
        val host = runCatching { java.net.URI(trimmed).host }.getOrNull()?.lowercase() ?: return null
        return when {
            host == "soundcloud.com" || host.endsWith(".soundcloud.com") -> MusicSourceKind.SOUNDCLOUD
            host == "bandcamp.com" || host.endsWith(".bandcamp.com") -> MusicSourceKind.BANDCAMP
            else -> null
        }
    }
}

/** A song as SoundCloud or Bandcamp describes it, before it becomes a queue entry. */
data class SourceSong(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val durationSeconds: Int,
    val pageUrl: String,
    val album: String = "",
    val year: Int? = null,
    /** The site's own play and like counts, where it shows them, and its genre and tags as one line. */
    val plays: Long = 0,
    val likes: Long = 0,
    val tags: String = "",
)

/** Where a song's audio is right now: a plain file, or an HLS playlist. */
data class SourceStream(
    val url: String,
    val isHls: Boolean,
)
