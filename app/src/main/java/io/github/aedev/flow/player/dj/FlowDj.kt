package io.github.aedev.flow.player.dj

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.radio.RadioWhy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/**
 * Fork (Milestone 2): the Flow DJ. With it on, when one radio song runs into the next, every [EVERY] songs, it says
 * what just played, what's next and why, while the music dips under it the way a radio host talks over an intro. In
 * Micah's or Trevor's voice the line is made with Phonon while the song before it plays, so it's ready on time; in the
 * phone's own voice it's spoken straight away. Nothing leaves the phone. A skip or a pause cuts it off; songs you pick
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
    private var endedId: String? = null
    private var radioSongs = 0

    /** Radio songs in a row, the one playing included, that are new to the listener. */
    private var newRun = 0
    private var ramp: Job? = null
    private var player: Player? = null
    private val clip = DjClip(scope)
    private var talking: Job? = null

    /** The next break's line, made ahead in a Phonon voice: for the song now playing into the one after it. */
    private var prepared: Prepared? = null
    private var preparing: Job? = null

    private class Prepared(
        val key: Pair<String, String>,
        val line: String,
        val voice: DjVoice,
        val pcm: FloatArray?,
    )

    fun attach(player: Player) {
        this.player = player
        ended = player.currentMediaItem?.mediaMetadata
        endedId = player.currentMediaItem?.mediaId
        player.addListener(this)
        scope.launch {
            combine(EnhancedMusicPlayerManager.radioReasons, settings.enabled, settings.voice, settings.phonon.state) { _, _, _, _ -> }
                .collect { prepareNext() }
        }
    }

    override fun onTimelineChanged(
        timeline: Timeline,
        reason: Int,
    ) = prepareNext()

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        val previous = ended
        val previousId = endedId
        ended = mediaItem?.mediaMetadata
        endedId = mediaItem?.mediaId
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) stop()
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && settings.enabled.value && mediaItem != null) {
            val why = EnhancedMusicPlayerManager.radioReasons.value[mediaItem.mediaId]
            val next = mediaItem.mediaMetadata
            newRun = if (why != null && FlowDjLines.isNew(why)) newRun + 1 else 0
            if (why != null && !next.title.isNullOrBlank() && radioSongs++ % EVERY == 0) {
                val line = lineFor(previous, next, why, seedOf(previousId, mediaItem.mediaId), newRun)
                val ahead = prepared?.takeIf { it.key == (previousId to mediaItem.mediaId) && it.line == line }
                prepared = null
                talk(line, ahead)
            }
        }
        prepareNext()
    }

    /** Makes the next break's line now, while this song plays, if the DJ will talk then in a Phonon voice. */
    private fun prepareNext() {
        val player = player ?: return
        val voice = settings.voice.value
        if (!settings.enabled.value || !voice.phonon || settings.phonon.state.value !is ModelState.On) return
        if (radioSongs % EVERY != 0) return
        val current = player.currentMediaItem ?: return
        val index = player.nextMediaItemIndex
        if (index == C.INDEX_UNSET) return
        val upcoming = player.getMediaItemAt(index)
        val why = EnhancedMusicPlayerManager.radioReasons.value[upcoming.mediaId] ?: return
        if (upcoming.mediaMetadata.title.isNullOrBlank()) return
        val key = current.mediaId to upcoming.mediaId
        val run = if (FlowDjLines.isNew(why)) newRun + 1 else 0
        val line = lineFor(current.mediaMetadata, upcoming.mediaMetadata, why, seedOf(current.mediaId, upcoming.mediaId), run)
        prepared?.let { if (it.key == key && it.line == line && it.voice == voice) return }
        preparing?.cancel()
        prepared = null
        preparing =
            scope.launch {
                prepared = Prepared(key, line, voice, settings.phonon.say(FlowDjLines.speakable(line), voice, Random.nextLong(1, SEEDS)))
            }
    }

    /** One break's wording, the same whenever the same two songs meet, so a take made ahead still fits. */
    private fun seedOf(
        endedId: String?,
        nextId: String,
    ): Int = (endedId.orEmpty() + '|' + nextId).hashCode().let { if (it == 0) 1 else it }

    private fun lineFor(
        ended: MediaMetadata?,
        next: MediaMetadata,
        why: RadioWhy,
        seed: Int,
        newRun: Int,
    ): String =
        FlowDjLines
            .lines(
                endedTitle = ended?.title?.toString().orEmpty(),
                endedArtist = ended?.artist?.toString().orEmpty(),
                title = next.title?.toString().orEmpty(),
                artist = next.artist?.toString().orEmpty(),
                why = why,
                seed = seed,
                newRun = newRun,
            ).joinToString(" ") { sentence ->
                if (sentence.plural) {
                    val count = sentence.args.first() as Int
                    context.resources.getQuantityString(sentence.res, count, count)
                } else {
                    context.getString(sentence.res, *sentence.args.toTypedArray())
                }
            }

    /**
     * Says [line]: the Phonon take made ahead if there is one, else a Phonon take made now if it's quick enough, else
     * the phone's own voice, so a break is never skipped because Phonon couldn't make it.
     */
    private fun talk(
        line: String,
        ahead: Prepared?,
    ) {
        ahead?.pcm?.let { return play(it) }
        val voice = settings.voice.value
        if (!voice.phonon || settings.phonon.state.value !is ModelState.On) return speak(FlowDjLines.speakable(line))
        // Made apart from the break, so the wait below can give up on time; the engine can't be stopped mid-line.
        val take = scope.async { settings.phonon.say(FlowDjLines.speakable(line), voice, Random.nextLong(1, SEEDS)) }
        talking =
            scope.launch {
                val pcm = withTimeoutOrNull(LATE_MS) { take.await() }
                if (pcm != null) play(pcm) else speak(FlowDjLines.speakable(line))
            }
    }

    private fun play(pcm: FloatArray) = clip.play(pcm, onStart = { fadeTo(DUCK) }, onEnd = { fadeTo(1f) })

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
        talking?.cancel()
        clip.stop()
        if (speech?.isSpeaking == true) speech?.stop()
        if (duck != 1f) fadeTo(1f)
    }

    fun release() {
        ramp?.cancel()
        talking?.cancel()
        preparing?.cancel()
        clip.stop()
        player?.removeListener(this)
        player = null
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

        /** How long a break can wait for a Phonon line made on the spot before the phone's voice says it instead. */
        const val LATE_MS = 4_000L
        const val SEEDS = 1_000_000L
    }
}
