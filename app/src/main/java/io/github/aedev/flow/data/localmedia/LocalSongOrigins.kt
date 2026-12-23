package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.video.downloader.tags.DownloadTagReader
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.utils.PerformanceDispatcher
import io.github.aedev.flow.utils.YouTubeLink
import io.github.aedev.flow.utils.parseYouTubeLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where a file on the device came from, as its own tags tell it: [youTubeId] is the YouTube song
 * it was downloaded from, [sourceUrl] the page it names, and [byFlow] whether Flow's own download
 * record is in it. Every field is null or false when the file does not say.
 */
data class LocalSongOrigin(
    val youTubeId: String?,
    val sourceUrl: String?,
    val byFlow: Boolean,
) {
    companion object {
        val UNKNOWN = LocalSongOrigin(youTubeId = null, sourceUrl = null, byFlow = false)

        /**
         * The origin [tags] give: Flow's download record first, then a watch address in the comment
         * or description, where yt-dlp and most taggers leave it.
         */
        fun of(tags: EmbeddedTags?): LocalSongOrigin {
            if (tags == null) return UNKNOWN
            val flow = tags.flow
            val written = listOfNotNull(flow?.sourceUrl, tags.comment, tags.description)
            val link = written.firstNotNullOfOrNull { text -> parseYouTubeLink(text) as? YouTubeLink.Video }
            val url = written.firstOrNull { it.trim().startsWith("https://") || it.trim().startsWith("http://") }?.trim()
            return LocalSongOrigin(
                youTubeId = flow?.videoId?.takeIf { it.isNotBlank() } ?: link?.id,
                sourceUrl = url,
                byFlow = flow != null,
            )
        }
    }
}

/**
 * Reads [LocalSongOrigin] for device songs once per file per run. A Flow download keeps the song's
 * YouTube id in its tags, so its station and radio follow the same YouTube song the download came
 * from rather than treating it as a file with nothing to follow.
 */
@Singleton
class LocalSongOrigins
    @Inject
    constructor(
        private val tagReader: DownloadTagReader,
    ) {
        private val known = ConcurrentHashMap<Long, LocalSongOrigin>()

        /** The origin of the device song [localId]; [LocalSongOrigin.UNKNOWN] for anything else or an unreadable file. */
        suspend fun of(localId: String): LocalSongOrigin {
            val mediaStoreId = LocalMediaIds.mediaStoreId(localId) ?: return LocalSongOrigin.UNKNOWN
            known[mediaStoreId]?.let { return it }
            val uri = LocalMediaIds.audioUri(localId) ?: return LocalSongOrigin.UNKNOWN
            val origin =
                withContext(PerformanceDispatcher.diskIO) {
                    try {
                        LocalSongOrigin.of(tagReader.read(uri))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            // A read that failed (a file mid-copy, a storage hiccup) is not kept, so the next radio
            // or station from this song reads it again instead of treating it as untagged all run.
            origin ?: return LocalSongOrigin.UNKNOWN
            known[mediaStoreId] = origin
            return origin
        }

        /** The YouTube song [localId] was downloaded from, when its tags name one. */
        suspend fun youTubeId(localId: String): String? = of(localId).youTubeId
    }
