package io.github.aedev.flow.data.video.downloader.tags

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MetadataRetriever
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.utils.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Reads the tags Flow embedded into a download (see [Mp4Remuxer] and [Mp4TagWriter]) back from a
 * file or content Uri. Files without Flow ids still yield their title, artist, album and cover,
 * falling back to the platform retriever when Media3 finds nothing. WAV files are read by [WavChunks].
 */
@OptIn(UnstableApi::class)
class DownloadTagReader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        suspend fun read(uri: Uri): EmbeddedTags? =
            withContext(Dispatchers.IO) {
                // Media3 reads no tags from a WAV file, so its own chunks stand in for the entries.
                val embedded = EmbeddedTags.fromEntries(context.wavEntries(uri) ?: entries(uri))
                if (embedded.flow != null) return@withContext embedded
                val platform = readWithPlatform(uri)
                val merged =
                    platform?.let { embedded.withFallback(it.title, it.artist, it.album, it.cover) } ?: embedded
                merged.takeIf { tags ->
                    tags.cover != null ||
                        listOf(tags.title, tags.artist, tags.album, tags.description, tags.comment, tags.lyrics).any { it != null }
                }
            }

        /**
         * Every metadata entry Media3 parses from the file's container, from all its tracks; empty on failure. Fork: a read
         * that runs out of time throws [TimedOut] instead, so the library doesn't keep the file as untagged.
         */
        internal suspend fun entries(uri: Uri): List<Metadata.Entry> =
            withContext(Dispatchers.IO) { withTimeoutOrNull(TIMEOUT_MS) { retrieveEntries(uri) } ?: throw TimedOut(uri) }

        /** Fork: a tag read that didn't finish, which is not the same as a file with no tags. */
        class TimedOut(
            uri: Uri,
        ) : java.io.IOException("Reading the tags of $uri timed out")

        private suspend fun retrieveEntries(uri: Uri): List<Metadata.Entry> =
            try {
                MetadataRetriever.Builder(context, MediaItem.fromUri(uri)).build().use { retriever ->
                    retriever.retrieveTrackGroups().await().metadataEntries()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Media3 metadata read failed for $uri: ${e.message}")
                emptyList()
            }

        private fun readWithPlatform(uri: Uri): EmbeddedTags? {
            val retriever = MediaMetadataRetriever()
            return try {
                if (uri.scheme == null || uri.scheme == "file") retriever.setDataSource(uri.path) else retriever.setDataSource(context, uri)
                EmbeddedTags(
                    flow = null,
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                    artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                    cover = retriever.embeddedPicture,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Platform metadata read failed for $uri: ${e.message}")
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private companion object {
            const val TAG = "DownloadTagReader"
            const val TIMEOUT_MS = 10_000L
        }
    }
