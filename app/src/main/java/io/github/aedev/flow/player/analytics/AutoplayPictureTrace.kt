package io.github.aedev.flow.player.analytics

import android.util.Log
import io.github.aedev.flow.player.error.PlayerDiagnostics
import io.github.aedev.flow.player.surface.FrameCounts

/**
 * What happened to the picture the last time the player moved to a video by itself (autoplay, the
 * queue, a gapless handoff) or turned picture back on: how long the thumbnail stayed up once the
 * video played and, when it stayed up too long, what the decoder had done meanwhile. Stats for
 * nerds shows it for the video on screen, so one copy of the panel carries what a stall on the
 * phone looked like from inside the player.
 */
internal object AutoplayPictureTrace {
    private const val TAG = "AutoplayPicture"

    enum class Outcome {
        /** The first frame came by itself. */
        ON_TIME,

        /** Frames were already reaching the screen under the thumbnail, so the thumbnail came down. */
        MARKED,

        /** Nothing was drawn, so the decoder was flushed with a seek to where the video was. */
        RESYNC,

        /** No video track was playing, so the video was loaded again. */
        RELOAD,

        /** Nothing came and nothing here could be done about it. */
        NOTHING,
    }

    /** The player's side of a picture that didn't come in time, as it stood at the last check. */
    data class Evidence(
        /** What the video decoder did between the video starting to play and the check. */
        val counts: FrameCounts,
        val videoSelected: Boolean,
        val surfaceValid: Boolean,
        /** Whether a first frame was marked for another video at the check; false when none was marked at all. */
        val markOnAnotherVideo: Boolean,
        /** How long after the video started playing the counts were read: the watch's last check. */
        val windowMs: Long = 3_000L,
    )

    data class Report(
        val videoId: String,
        /** How the player got to the video: "gapless", "preloaded", "loaded" or "picture back on". */
        val path: String,
        /** From the video playing to its picture showing; null while it hasn't. */
        val pictureMs: Long?,
        val outcome: Outcome,
        val evidence: Evidence? = null,
    )

    @Volatile
    var last: Report? = null
        private set

    fun record(report: Report) {
        last = report
        val message =
            "${report.videoId} path=${report.path} outcome=${report.outcome} pictureMs=${report.pictureMs ?: -1}" +
                (report.evidence?.let { " evidence=$it" } ?: "")
        Log.w(TAG, message)
        PlayerDiagnostics.logWarning(TAG, message)
    }

    /** The reason a watch was started for, as the path the player took to the video. */
    fun pathOf(reason: String): String =
        when (reason) {
            "gapless" -> "gapless"
            "preloaded" -> "preloaded"
            "restore" -> "picture back on"
            else -> "loaded"
        }
}
