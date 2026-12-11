package io.github.aedev.flow.data.localmedia

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a media file's own stream says about itself, which MediaStore does not keep. */
data class MediaFileFormat(
    val codec: String? = null,
    val frameRate: Int? = null,
    val bitrateKbps: Long? = null,
    val sampleRateHz: Int? = null,
    val channels: Int? = null,
)

/**
 * Reads [uri]'s main stream: its video stream when it has one, else its audio. Empty when the file
 * cannot be read. The audio stream's rate and channels come from the audio stream either way.
 */
suspend fun readMediaFileFormat(
    context: Context,
    uri: Uri,
): MediaFileFormat =
    withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
            val audio = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            val main = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: audio
            MediaFileFormat(
                codec = main?.getString(MediaFormat.KEY_MIME)?.substringAfter('/'),
                frameRate = main?.numberOrNull(MediaFormat.KEY_FRAME_RATE)?.toInt(),
                bitrateKbps = main?.numberOrNull(MediaFormat.KEY_BIT_RATE)?.toLong()?.let { it / 1_000L },
                sampleRateHz = audio?.numberOrNull(MediaFormat.KEY_SAMPLE_RATE)?.toInt(),
                channels = audio?.numberOrNull(MediaFormat.KEY_CHANNEL_COUNT)?.toInt(),
            )
        } catch (_: Exception) {
            MediaFileFormat()
        } finally {
            extractor.release()
        }
    }

/** Containers store rates as either an int or a float; read whichever this one used. */
private fun MediaFormat.numberOrNull(key: String): Number? {
    if (!containsKey(key)) return null
    return runCatching { getInteger(key) }.getOrNull() ?: runCatching { getFloat(key) }.getOrNull()
}
