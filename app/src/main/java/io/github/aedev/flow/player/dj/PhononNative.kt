package io.github.aedev.flow.player.dj

import androidx.annotation.Keep

/**
 * Fork (Milestone 2): the Flow DJ's voice engine, libflowphonon.so, built from phonon/ for arm64 phones only. On any
 * other phone, or if it can't load, [loaded] is false and the DJ speaks in the phone's own voice.
 */
@Keep
internal object PhononNative {
    val loaded: Boolean by lazy { runCatching { System.loadLibrary("flowphonon") }.isSuccess }

    /** Loads the model in [dir]; 0 if it couldn't, with [lastError] saying why. */
    @JvmStatic external fun open(
        dir: String,
        threads: Int,
    ): Long

    @JvmStatic external fun addVoice(
        handle: Long,
        name: String,
        path: String,
    ): Boolean

    /** [line] as 24 kHz mono samples in [voice], or null with [lastError] saying why. */
    @JvmStatic external fun say(
        handle: Long,
        line: String,
        voice: String,
        temperature: Float,
        seed: Long,
        durationDelta: Float,
    ): FloatArray?

    @JvmStatic external fun lastError(): String

    @JvmStatic external fun close(handle: Long)
}
