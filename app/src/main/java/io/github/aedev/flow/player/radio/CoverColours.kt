package io.github.aedev.flow.player.radio

import android.content.Context
import android.graphics.Bitmap
import androidx.collection.LruCache
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The main colour of each song's cover, for the radio's cover colour link. Only covers already on
 * the phone are read (nothing is downloaded for this), a few more on each call so the first radio
 * waits on none of them, and each cover is read once per run of the app.
 */
@Singleton
class CoverColours
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val imageLoader: ImageLoader,
    ) {
        private val known = LruCache<String, CoverColour>(KNOWN_MAX)
        private val absent = LruCache<String, Boolean>(ABSENT_MAX)

        /** The colours known for [tracks] by song id, after reading up to [READS_PER_CALL] more; the first track's cover is read first. */
        suspend fun of(tracks: List<MusicTrack>): Map<String, CoverColour> {
            val out = HashMap<String, CoverColour>()
            val unread = ArrayList<Pair<String, String>>()
            tracks.forEach { track ->
                val url = coverOf(track) ?: return@forEach
                val colour = known[url]
                if (colour != null) {
                    out[track.videoId] = colour
                } else if (absent[url] == null) {
                    unread += track.videoId to url
                }
            }
            val reads = (unread.take(1) + unread.drop(1).shuffled()).take(READS_PER_CALL)
            withTimeoutOrNull(READ_BUDGET_MS) {
                reads.forEach { (id, url) ->
                    val colour = read(url)
                    if (colour == null) {
                        absent.put(url, true)
                    } else {
                        known.put(url, colour)
                        out[id] = colour
                    }
                }
            }
            return out
        }

        private suspend fun read(url: String): CoverColour? {
            val request =
                ImageRequest
                    .Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(SAMPLE_PX)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build()
            val result = imageLoader.execute(request) as? SuccessResult ?: return null
            return withContext(Dispatchers.Default) { mainColour(result.image.toBitmap()) }
        }

        private fun mainColour(bitmap: Bitmap): CoverColour? =
            Palette
                .from(bitmap)
                .maximumColorCount(PALETTE_COLOURS)
                .generate()
                .dominantSwatch
                ?.hsl
                ?.let { (hue, saturation, lightness) -> CoverColour(hue, saturation, lightness) }

        /** The cover as the song lists show it, which is the copy most likely to be on the phone already. */
        private fun coverOf(track: MusicTrack): String? = track.listThumbnailUrl.ifBlank { track.thumbnailUrl }.takeIf { it.isNotBlank() }

        private companion object {
            const val KNOWN_MAX = 2_000
            const val ABSENT_MAX = 2_000
            const val READS_PER_CALL = 48
            const val READ_BUDGET_MS = 2_500L
            const val SAMPLE_PX = 64
            const val PALETTE_COLOURS = 8
        }
    }
