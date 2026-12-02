package io.github.aedev.flow.player.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Fork: the music player's hi-res output switch, off by default. On, 24-bit and 32-bit files reach
 * Android as 32-bit float instead of being cut to 16-bit. Media3 writes float output past every
 * audio processor but gapless trimming, so those files skip the equalizer, speed and pitch; every
 * other song stays on the 16-bit path with all of them. Kept on this device only and read when the
 * music player is built, so a change applies the next time music starts.
 */
class HiResOutputSetting(
    context: Context,
) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_FLOAT_OUTPUT, false)

    fun setEnabled(enabled: Boolean) = prefs.edit { putBoolean(KEY_FLOAT_OUTPUT, enabled) }

    private companion object {
        const val FILE = "fork_audio"
        const val KEY_FLOAT_OUTPUT = "float_output"
    }
}

/** Whether a source's samples are finer than 16-bit, the only ones float output keeps more of. */
@OptIn(UnstableApi::class)
internal fun isHiResPcm(pcmEncoding: Int): Boolean = Util.isEncodingHighResolutionPcm(pcmEncoding)

/**
 * With float output on, Media3 asks every platform decoder for float, which would send AAC, Opus
 * and MP3 past the equalizer too. This renderer keeps float for sources that are hi-res to begin
 * with (a 24-bit FLAC says so in its stream info) and asks for 16-bit otherwise.
 */
@OptIn(UnstableApi::class)
internal class HiResAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
) : MediaCodecAudioRenderer(
        context,
        codecAdapterFactory,
        mediaCodecSelector,
        enableDecoderFallback,
        eventHandler,
        eventListener,
        audioSink,
    ) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxInputSize: Int,
        codecOperatingRate: Float,
    ): MediaFormat {
        val mediaFormat = super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !mediaFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) return mediaFormat
        if (mediaFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_FLOAT || isHiResPcm(format.pcmEncoding)) {
            return mediaFormat
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mediaFormat.removeKey(MediaFormat.KEY_PCM_ENCODING)
        } else {
            mediaFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }
        return mediaFormat
    }
}

/** Puts [HiResAudioRenderer] in the platform decoder's place when [floatOutput] is on. */
@OptIn(UnstableApi::class)
internal open class HiResRenderersFactory(
    context: Context,
    private val floatOutput: Boolean,
) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        if (!floatOutput) return
        val index = out.indexOfFirst { it.javaClass == MediaCodecAudioRenderer::class.java }
        if (index < 0) return
        out[index] =
            HiResAudioRenderer(
                context,
                codecAdapterFactory,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                audioSink,
            )
    }
}
