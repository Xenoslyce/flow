package io.github.aedev.flow.data.recommendation.music.mood

/**
 * Fork (Milestone 2): the hand-off between the music player's audio and the mood model. [MoodMemory] arms it for one
 * song at a time; the player's mood tap copies [SECONDS] of that song's sound, as it plays, and hands it back. Nothing
 * is recorded while it's not armed, and nothing leaves the phone.
 */
object MoodCapture {
    const val SECONDS = 12

    /** Whether the mood model is on, so the tap joins the audio chain; read when the player sets its format. */
    @Volatile
    var enabled: Boolean = false
        internal set

    /** The song to listen to now, by its history key; null when nothing should be copied. */
    @Volatile
    var armed: String? = null
        internal set

    @Volatile
    internal var receiver: ((key: String, samples: FloatArray, rate: Int) -> Unit)? = null

    /** The tap finished copying [key]: [samples] is mono at [rate]. */
    fun deliver(
        key: String,
        samples: FloatArray,
        rate: Int,
    ) {
        if (armed == key) armed = null
        receiver?.invoke(key, samples, rate)
    }
}
