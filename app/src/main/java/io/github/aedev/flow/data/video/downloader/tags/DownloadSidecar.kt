package io.github.aedev.flow.data.video.downloader.tags

import android.util.Log
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The tags of a download whose container the app cannot embed them into, kept as a small JSON file
 * beside the media file. The name has no extension on purpose, so no scanner or music app lists it
 * as a song. Readers look here when the file itself could not be tagged.
 */
object DownloadSidecar {
    /** The containers [Mp4TagWriter] can carry tags in, so anything else is what a sidecar is for. */
    val EMBEDDABLE = setOf("mp4", "m4a")

    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }
    private val lock = Any()

    fun isEmbeddable(file: File): Boolean = file.extension.lowercase() in EMBEDDABLE

    /** The sidecar path for [media]: `song.m4a` becomes `song.m4a.flowtags`. */
    fun fileFor(media: File): File = File(media.parentFile, "${media.name}$SUFFIX")

    /**
     * Writes the tags beside [media]. The JSON goes to a temporary file first and is then moved over
     * the old sidecar, so a crash leaves either the previous tags or the new ones, never half of each.
     */
    @Throws(IOException::class)
    fun write(
        media: File,
        tags: DownloadTags,
        cover: ByteArray? = null,
    ) {
        val target = fileFor(media)
        val body = json.encodeToString(SidecarBody.serializer(), SidecarBody(tags = tags, coverBase64 = cover?.let(::encodeBase64)))
        synchronized(lock) {
            val temp = File(target.parentFile, ".${target.name}$TEMP_SUFFIX")
            try {
                temp.writeText(body)
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    /** The tags stored beside [media], or null when there is none or it cannot be read. */
    fun read(media: File): EmbeddedTags? {
        val sidecar = fileFor(media)
        if (!sidecar.isFile) return null
        val body =
            try {
                json.decodeFromString(SidecarBody.serializer(), sidecar.readText())
            } catch (e: IOException) {
                Log.w(TAG, "Sidecar unreadable for ${media.name}", e)
                return null
            } catch (e: SerializationException) {
                Log.w(TAG, "Sidecar damaged for ${media.name}", e)
                return null
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Sidecar damaged for ${media.name}", e)
                return null
            }
        val tags = body.tags
        return EmbeddedTags(
            flow = tags,
            title = tags.title,
            artist = tags.displayArtist(),
            album = tags.album,
            cover = body.coverBase64?.let(::decodeBase64),
            albumArtist = tags.albumArtist,
            trackNumber = tags.trackNumber,
            trackTotal = tags.trackTotal,
            discNumber = tags.discNumber,
            genre = tags.genre,
            releaseDate = tags.releaseDate,
            description = tags.description,
            lyrics = tags.lyrics,
        )
    }

    fun delete(media: File) {
        val sidecar = fileFor(media)
        if (sidecar.exists() && !sidecar.delete()) Log.w(TAG, "Sidecar not removed for ${media.name}")
    }

    private fun encodeBase64(bytes: ByteArray): String =
        java.util.Base64
            .getEncoder()
            .encodeToString(bytes)

    private fun decodeBase64(text: String): ByteArray? =
        try {
            java.util.Base64
                .getDecoder()
                .decode(text)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Cover in sidecar is not base64", e)
            null
        }

    private const val TAG = "DownloadSidecar"
    const val SUFFIX = ".flowtags"
    private const val TEMP_SUFFIX = ".tmp"
}

@kotlinx.serialization.Serializable
internal class SidecarBody(
    val tags: DownloadTags,
    val coverBase64: String? = null,
)
