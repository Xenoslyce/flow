package io.github.aedev.flow.data.localmedia

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.collection.LruCache
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.IOException

/** Memory cache keys for local artwork start with this, so a picked cover can drop them all. */
const val LOCAL_ARTWORK_KEY_PREFIX = "local-art:"
private const val MAX_REMEMBERED_MISSES = 512

/** Keys a [LocalArtwork] in Coil's memory cache by its album or song, never by the row that drew it. */
class LocalArtworkKeyer : Keyer<LocalArtwork> {
    override fun key(
        data: LocalArtwork,
        options: Options,
    ): String = LOCAL_ARTWORK_KEY_PREFIX + data.key
}

/**
 * Loads a [LocalArtwork] off the main thread, on the retriever dispatcher. It looks in the album's
 * songs for the first picture big enough for the drawn size (else the biggest) and hands the encoded
 * bytes to Coil, which decodes them at the drawn size: a hardware bitmap where the request allows,
 * so the pixels sit in graphics memory instead of the native heap, and RGB 565 on low-RAM phones.
 * An album with no picture is remembered for the process, so scrolling past it never reads again.
 */
class LocalArtworkFetcher(
    private val context: Context,
    private val artwork: LocalArtwork,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): FetchResult =
        withContext(PerformanceDispatcher.mediaRetriever) {
            if (misses[artwork.key] != null) throw IOException("No artwork for ${artwork.key}")
            val cap = artworkCapPx(context)
            val target = localArtworkTargetPx(options.size.width.pxOrElse { cap }, options.size.height.pxOrElse { cap }, cap)
            val uris = artwork.uris.map(Uri::parse)
            val covers = uris.asSequence().mapNotNull { MediaStoreThumbnails.coverBytes(context, it) }.map(::SizedCover)
            largestCover(covers, target, SizedCover::shortSide)?.let { cover ->
                return@withContext SourceFetchResult(
                    source = ImageSource(Buffer().write(cover.bytes), options.fileSystem),
                    mimeType = null,
                    dataSource = DataSource.DISK,
                )
            }
            // The platform reads the same embedded picture, so only the first song is worth asking.
            uris.firstOrNull()?.let { MediaStoreThumbnails.platformThumbnail(context, it, target) }?.let { bitmap ->
                return@withContext ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
            }
            misses.put(artwork.key, true)
            throw IOException("No artwork for ${artwork.key}")
        }

    class Factory(
        private val context: Context,
    ) : Fetcher.Factory<LocalArtwork> {
        override fun create(
            data: LocalArtwork,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = LocalArtworkFetcher(context.applicationContext, data, options)
    }

    companion object {
        private val misses = LruCache<String, Boolean>(MAX_REMEMBERED_MISSES)

        /** Forgets which albums had no picture, after a cover is picked or removed. */
        fun forgetMisses() = misses.evictAll()
    }
}

/** An encoded cover and its short side in pixels, read from its header without decoding it. */
private class SizedCover(
    val bytes: ByteArray,
) {
    val shortSide: Int by lazy {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        minOf(bounds.outWidth, bounds.outHeight)
    }
}

/** The largest artwork the screen can show: a square as wide as its shorter side. */
internal fun artworkCapPx(context: Context): Int {
    val metrics = context.resources.displayMetrics
    return minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
}
