package io.github.aedev.flow.data.localmedia

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.video.downloader.tags.DownloadSidecar
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagReader
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.data.video.downloader.tags.MatroskaTextTags
import io.github.aedev.flow.data.video.downloader.tags.WavChunks
import io.github.aedev.flow.data.video.downloader.tags.isWavFile
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One file's read, kept until the file changes. [titleless] is whether the platform's reader finds
 * no title either; it is asked only when a file without one is no longer titled by its name.
 */
@Serializable
internal data class StoredEmbeddedText(
    val stamp: String,
    val text: EmbeddedText,
    val titleless: Boolean? = null,
    /** The reader's version: a read made by an older reader is read again once. */
    val version: Int = 0,
)

/**
 * Reads the title, artist and album straight from each device file's container, the way players
 * with their own parsers show them: Media3 for MP4, MP3, FLAC and Ogg, [MatroskaTextTags] for
 * Matroska and WebM, [WavChunks] for WAV. Every file is read once; the results are kept on disk
 * until it changes.
 */
@OptIn(UnstableApi::class)
@Singleton
class LocalEmbeddedTags
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val tagReader: DownloadTagReader,
    ) {
        private val lock = Mutex()
        private var stored: MutableMap<Long, StoredEmbeddedText>? = null
        private val file: File get() = File(context.filesDir, FILE_NAME)

        /** [library] with every read already kept, after reading the files whose MediaStore text looks damaged. */
        internal suspend fun withKnown(library: LocalLibrary): LocalLibrary {
            readMissing(library.items().filter { it.looksDamaged() })
            return applied(library)
        }

        /** [library] with every file read, reading the ones not read yet; forgets files that are gone. */
        internal suspend fun withAll(library: LocalLibrary): LocalLibrary {
            readMissing(library.items())
            checkRenamed(library.items())
            lock.withLock {
                val ids = library.items().mapTo(HashSet()) { it.id }
                val all = loaded()
                if (all.keys.retainAll(ids)) save(all)
            }
            return applied(library)
        }

        /** The text of the device file [uri] points at, from the kept read when there is one. */
        suspend fun forFile(
            mediaStoreId: Long,
            uri: Uri,
        ): EmbeddedText = lock.withLock { loaded()[mediaStoreId]?.text } ?: read(uri) ?: EmbeddedText()

        private suspend fun readMissing(items: List<LocalMediaItem>) {
            val missing =
                lock.withLock {
                    loaded().let { all ->
                        items.filter {
                            all[it.id]?.let { kept ->
                                kept.stamp != it.fileStamp ||
                                    kept.version != it.readVersion
                            }
                                ?: true
                        }
                    }
                }
            if (missing.isEmpty()) return
            val reads = mutableListOf<Pair<Long, StoredEmbeddedText>>()
            try {
                missing.chunked(PARALLEL_READS).forEach { round ->
                    reads +=
                        coroutineScope {
                            round
                                .map { item ->
                                    async {
                                        // Fork: a read that failed isn't kept, so the next pass tries the file again.
                                        read(Uri.parse(item.contentUri))?.let { text ->
                                            item.id to StoredEmbeddedText(item.fileStamp, text, version = item.readVersion)
                                        }
                                    }
                                }.awaitAll()
                                .filterNotNull()
                        }
                }
            } finally {
                withContext(NonCancellable) {
                    lock.withLock {
                        val all = loaded()
                        reads.forEach { (id, read) -> all[id] = read }
                        if (reads.isNotEmpty()) save(all)
                    }
                }
            }
        }

        /**
         * Asks the platform's reader about each untitled file whose MediaStore title no longer
         * matches its name. Media3 skips some tags MediaStore reads (ID3v1, AVI, ASF), so only a
         * file neither finds a title in was titled by a name it has since lost.
         */
        private suspend fun checkRenamed(items: List<LocalMediaItem>) {
            val unknown =
                lock.withLock {
                    val all = loaded()
                    items.filter { item ->
                        val stored = all[item.id]
                        stored != null &&
                            stored.stamp == item.fileStamp &&
                            stored.text.title == null &&
                            stored.titleless == null &&
                            item.fileTitle.let { it != null && it != item.title }
                    }
                }
            if (unknown.isEmpty()) return
            val checks = withContext(PerformanceDispatcher.diskIO) { unknown.map { it.id to platformTitleless(Uri.parse(it.contentUri)) } }
            lock.withLock {
                val all = loaded()
                checks.forEach { (id, titleless) -> all[id]?.let { all[id] = it.copy(titleless = titleless) } }
                save(all)
            }
        }

        private fun platformTitleless(uri: Uri): Boolean {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).isNullOrBlank()
            } catch (e: Exception) {
                Log.w(TAG, "Reading the title of $uri failed: ${e.message}")
                false
            } finally {
                retriever.release()
            }
        }

        private suspend fun applied(library: LocalLibrary): LocalLibrary {
            val all = lock.withLock { HashMap(loaded()) }

            fun List<LocalMediaItem>.applied() =
                map { item ->
                    all[item.id]?.takeIf { it.stamp == item.fileStamp }?.let { item.withEmbeddedText(it.text, it.titleless == true) }
                        ?: item
                }
            return library.copy(videos = library.videos.applied(), music = library.music.applied())
        }

        /**
         * The tags a download keeps beside a container Flow cannot tag. The sidecar wins when it
         * carries a value, because it is the tag set Flow wrote and checked; the file fills the rest.
         */
        private fun sidecarOf(uri: Uri): EmbeddedText? {
            val media =
                when (uri.scheme) {
                    ContentResolver.SCHEME_FILE -> uri.path?.let(::File)
                    else -> null
                } ?: return null
            val tags = DownloadSidecar.read(media)?.flow ?: return null
            val joined =
                tags.artists
                    .joinToString(", ")
                    .ifBlank { tags.albumArtist.orEmpty() }
                    .takeIf(String::isNotBlank)
            val credits = localCredits(tags.artists, tags.channelName, emptyList(), joined)
            return EmbeddedText(
                title = tags.title,
                artist =
                    tags.artists
                        .joinToString(", ")
                        .ifBlank { tags.albumArtist.orEmpty() }
                        .takeIf(String::isNotBlank),
                album = tags.album,
                albumArtist = tags.albumArtist,
                trackNumber = tags.trackNumber,
                trackTotal = tags.trackTotal,
                discNumber = tags.discNumber,
                genre = tags.genre,
                year = tags.releaseDate?.take(4)?.toIntOrNull(),
                fromSidecar = true,
                artists = credits.names.takeIf { it.size > 1 || credits.source != LocalArtistSource.TAG }.orEmpty(),
                artistSource = credits.source?.takeIf { it != LocalArtistSource.TAG },
            )
        }

        private suspend fun read(uri: Uri): EmbeddedText? =
            withContext(PerformanceDispatcher.diskIO) {
                try {
                    val embedded = readOwnParsers(uri) ?: readWithMedia3(uri)
                    sidecarOf(uri)?.mergedUnder(embedded) ?: embedded
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Reading the tags of $uri failed: ${e.message}")
                    null
                }
            }

        /**
         * The tags of the containers Media3 drops them from, through one open of the file: Matroska
         * and WebM by [MatroskaTextTags], WAV by [WavChunks]. Null for every other container.
         */
        private fun readOwnParsers(uri: Uri): EmbeddedText? =
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                    MatroskaTextTags.read(channel)?.let(::matroskaText)
                        ?: WavChunks.entries(channel, withPictures = false)?.let(::textOf)
                }
            }

        private fun matroskaText(tags: Map<String, String>): EmbeddedText =
            EmbeddedText(
                title = embeddedField(tags[MatroskaTextTags.TITLE]),
                artist = embeddedField(tags[MatroskaTextTags.ARTIST]),
                album = embeddedField(tags[MatroskaTextTags.ALBUM]),
                albumArtist = embeddedField(tags["ALBUMARTIST"]),
                genre = embeddedField(tags["GENRE"]),
            )

        private suspend fun readWithMedia3(uri: Uri): EmbeddedText = textOf(tagReader.entries(uri))

        private fun textOf(entries: List<Metadata.Entry>): EmbeddedText {
            val tags = EmbeddedTags.fromEntries(entries, readCover = false)
            // FLAC, Ogg and Opus keep their tags as Vorbis comments, which the shared reader only
            // reads for lyrics and descriptions; MediaStore has no genre or album artist column.
            val vorbis = vorbisFields(entries)
            val tagValues =
                entries.firstNotNullOfOrNull { (it as? TextInformationFrame)?.takeIf { frame -> frame.id == ID3_ARTIST }?.values }
                    ?: vorbis[VORBIS_ARTIST].orEmpty()
            val artist = embeddedField(tags.artist) ?: vorbis.first(VORBIS_ARTIST)
            val credits = localCredits(tags.flow?.artists.orEmpty(), tags.flow?.channelName, tagValues, artist)
            return EmbeddedText(
                title = embeddedField(tags.title) ?: vorbis.first(VORBIS_TITLE),
                artist = artist,
                album = embeddedField(tags.album) ?: vorbis.first(VORBIS_ALBUM),
                albumArtist =
                    embeddedField(tags.albumArtist) ?: vorbis.first(VORBIS_ALBUM_ARTIST) ?: vorbis.first(VORBIS_ALBUM_ARTIST_SPACED),
                trackNumber = tags.trackNumber ?: vorbis.number(VORBIS_TRACK),
                trackTotal = tags.trackTotal ?: vorbis.number(VORBIS_TRACK_TOTAL) ?: vorbis.number(VORBIS_TOTAL_TRACKS),
                discNumber = tags.discNumber ?: vorbis.number(VORBIS_DISC),
                genre = embeddedField(tags.genre) ?: vorbis.first(VORBIS_GENRE),
                // Fork: ID3v2.3 and v2.2 keep the year in TYER and TYE, which most MP3 taggers write.
                year =
                    (
                        tags.releaseDate ?: vorbis.first(
                            VORBIS_DATE,
                        ) ?: frameText(entries, ID3_YEAR, ID3_YEAR_V22)
                    )?.take(4)?.toIntOrNull(),
                artists = credits.names.takeIf { it.size > 1 || credits.source != LocalArtistSource.TAG }.orEmpty(),
                artistSource = credits.source?.takeIf { it != LocalArtistSource.TAG },
            )
        }

        /** The reader version a file's kept read must carry, or it is read again. */
        private val LocalMediaItem.readVersion: Int
            get() = if (isWavFile(mimeType, fileName)) WAV_READ_VERSION else READ_VERSION

        private fun loaded(): MutableMap<Long, StoredEmbeddedText> =
            stored ?: runCatching { json.decodeFromString(serializer, file.readText()) }
                .getOrDefault(emptyMap())
                .toMutableMap()
                .also { stored = it }

        private fun save(all: Map<Long, StoredEmbeddedText>) {
            runCatching { file.writeText(json.encodeToString(serializer, all)) }
                .onFailure { Log.w(TAG, "Could not keep the files' tags", it) }
        }

        private companion object {
            const val TAG = "LocalEmbeddedTags"
            const val FILE_NAME = "local_embedded_tags.json"
            const val PARALLEL_READS = 4

            /**
             * 1: credits, Vorbis comments and genres are read. 3 (fork): ID3v2.3 years are read, so every
             * file read before is read again once.
             */
            const val READ_VERSION = 3

            /**
             * 2, WAV files only: their ID3 and `INFO` chunks are read, so a WAV read by version 1 is
             * read again once. 3 (fork): years, as for every file.
             */
            const val WAV_READ_VERSION = 3
            const val ID3_ARTIST = "TPE1"
            const val ID3_YEAR = "TYER"
            const val ID3_YEAR_V22 = "TYE"
            const val VORBIS_TITLE = "TITLE"
            const val VORBIS_ARTIST = "ARTIST"
            const val VORBIS_ALBUM = "ALBUM"
            const val VORBIS_ALBUM_ARTIST = "ALBUMARTIST"
            const val VORBIS_ALBUM_ARTIST_SPACED = "ALBUM ARTIST"
            const val VORBIS_TRACK = "TRACKNUMBER"
            const val VORBIS_TRACK_TOTAL = "TRACKTOTAL"
            const val VORBIS_TOTAL_TRACKS = "TOTALTRACKS"
            const val VORBIS_DISC = "DISCNUMBER"
            const val VORBIS_GENRE = "GENRE"
            const val VORBIS_DATE = "DATE"
            val json = Json { ignoreUnknownKeys = true }
            val serializer = MapSerializer(Long.serializer(), StoredEmbeddedText.serializer())
        }
    }

private fun LocalLibrary.items(): List<LocalMediaItem> = videos + music

/** Every Vorbis comment by its upper-cased name, each value trimmed, in file order. */
internal fun vorbisFields(entries: List<Metadata.Entry>): Map<String, List<String>> =
    entries
        .filterIsInstance<VorbisComment>()
        .mapNotNull { comment -> embeddedField(comment.value)?.let { comment.key.uppercase() to it } }
        .groupBy({ it.first }, { it.second })

private fun Map<String, List<String>>.first(key: String): String? = get(key)?.firstOrNull()

/** The first value of the ID3 text frame named by any of [ids]. */
private fun frameText(
    entries: List<Metadata.Entry>,
    vararg ids: String,
): String? =
    entries.firstNotNullOfOrNull { entry ->
        (entry as? TextInformationFrame)
            ?.takeIf { it.id in ids }
            ?.values
            ?.firstOrNull()
            ?.let(::embeddedField)
    }

/** "3" and "3/12" both read as 3. */
private fun Map<String, List<String>>.number(key: String): Int? =
    first(key)
        ?.substringBefore('/')
        ?.trim()
        ?.toIntOrNull()
        ?.takeIf { it > 0 }

/** [other] wins on every value it carries; the sidecar fills the rest. */
private fun EmbeddedText.mergedUnder(other: EmbeddedText) =
    EmbeddedText(
        title = other.title ?: title,
        artist = other.artist ?: artist,
        album = other.album ?: album,
        albumArtist = other.albumArtist ?: albumArtist,
        trackNumber = other.trackNumber ?: trackNumber,
        trackTotal = other.trackTotal ?: trackTotal,
        discNumber = other.discNumber ?: discNumber,
        genre = other.genre ?: genre,
        year = other.year ?: year,
        fromSidecar = true,
        artists = if (other.artist != null) other.artists else artists,
        artistSource = if (other.artist != null) other.artistSource else artistSource,
    )
