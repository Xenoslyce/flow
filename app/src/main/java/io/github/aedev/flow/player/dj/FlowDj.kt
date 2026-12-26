package io.github.aedev.flow.player.dj

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Fork (Milestone 2): the Flow DJ. With it on, when one radio song runs into the next, every [EVERY] songs, it says
 * what just played, what's next and why, in the phone's own text-to-speech voice, while the music dips under it the
 * way a radio host talks over an intro. Nothing leaves the phone. A skip or a pause cuts it off; songs you pick
 * yourself, outside radio, get nothing.
 */
internal class FlowDj(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: FlowDjSettings,
    /** Sets the player's volume again, with [duck] in it. */
    private val applyVolume: () -> Unit,
) : Player.Listener {
    /** The share of the music's volume while the DJ talks: 1 when it's quiet. */
    var duck: Float = 1f
        private set

    private var speech: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var ended: MediaMetadata? = null
    private var radioSongs = 0
    private var ramp: Job? = null

    fun attach(player: Player) {
        ended = player.currentMediaItem?.mediaMetadata
        player.addListener(this)
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        val previous = ended
        ended = mediaItem?.mediaMetadata
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return stop()
        if (!settings.enabled.value || mediaItem == null) return
        val why = EnhancedMusicPlayerManager.radioReasons.value[mediaItem.mediaId] ?: return
        val next = mediaItem.mediaMetadata
        if (next.title.isNullOrBlank() || radioSongs++ % EVERY != 0) return
        val line =
            FlowDjLines
                .lines(
                    endedTitle = previous?.title?.toString().orEmpty(),
                    endedArtist = previous?.artist?.toString().orEmpty(),
                    title = next.title?.toString().orEmpty(),
                    artist = next.artist?.toString().orEmpty(),
                    why = why,
                ).joinToString(" ") { sentence ->
                    if (sentence.plural) {
                        val count = sentence.args.first() as Int
                        context.resources.getQuantityString(sentence.res, count, count)
                    } else {
                        context.getString(sentence.res, *sentence.args.toTypedArray())
                    }
                }
        speak(line)
    }

    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        if (!playWhenReady) stop()
    }

    private fun speak(text: String) {
        if (speech == null) {
            speech =
                TextToSpeech(context.applicationContext) { status ->
                    scope.launch {
                        ready = status == TextToSpeech.SUCCESS
                        if (!ready) Log.w(TAG, "No text-to-speech voice on this phone")
                        pending?.let { if (ready) say(it) }
                        pending = null
                    }
                }.apply {
                    setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit

                            override fun onDone(utteranceId: String?) {
                                scope.launch { fadeTo(1f) }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                scope.launch { fadeTo(1f) }
                            }

                            override fun onStop(
                                utteranceId: String?,
                                interrupted: Boolean,
                            ) {
                                scope.launch { fadeTo(1f) }
                            }
                        },
                    )
                }
        }
        if (ready) say(text) else pending = text
    }

    private fun say(text: String) {
        fadeTo(DUCK)
        speech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
    }

    /** Cuts the DJ off and brings the music back up. */
    fun stop() {
        pending = null
        if (speech?.isSpeaking == true) speech?.stop()
        if (duck != 1f) fadeTo(1f)
    }

    fun release() {
        ramp?.cancel()
        speech?.shutdown()
        speech = null
        duck = 1f
    }

    /** Eases [duck] to [target] over [RAMP_MS], so the music dips and comes back rather than jumping. */
    private fun fadeTo(target: Float) {
        ramp?.cancel()
        val from = duck
        ramp =
            scope.launch {
                for (step in 1..RAMP_STEPS) {
                    duck = from + (target - from) * step / RAMP_STEPS
                    applyVolume()
                    delay(RAMP_MS / RAMP_STEPS)
                }
            }
    }

    private companion object {
        const val TAG = "FlowDj"
        const val UTTERANCE = "flow_dj"

        /** Talks on the first radio song that follows another, then every third. */
        const val EVERY = 3
        const val DUCK = 0.3f
        const val RAMP_MS = 400L
        const val RAMP_STEPS = 8
    }
}
