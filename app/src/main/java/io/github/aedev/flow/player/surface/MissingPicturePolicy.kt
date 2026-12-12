package io.github.aedev.flow.player.surface

/**
 * A video the player moved on to by itself, or turned picture back on for, can end up playing its
 * sound with no picture: the stage keeps the thumbnail up until that video's first frame, so the
 * viewer sees a frozen thumbnail while the audio carries on, and only leaving the video and opening
 * it again brought the picture back. This decides what the player does about it on its own.
 */
internal object MissingPicturePolicy {
    enum class Action {
        /** Nothing is wrong, or nothing here can be done about it. */
        NONE,

        /** A video track is playing but drew nothing: flush the codec, as a surface re-attach does. */
        RESYNC,

        /** The window has no video track to draw: load the video again, as opening it by hand does. */
        RELOAD,
    }

    /**
     * @param watchedVideoId the video the watch was started for.
     * @param currentVideoId the video the player is on now.
     * @param firstFrameVideoId the video whose first frame last reached the surface.
     * @param playing the player is ready and meant to play.
     * @param videoOff the viewer or the app turned picture off (sound only, or a restore still waiting).
     * @param surfaceValid there is a surface for a frame to land on.
     * @param videoSelected a video track is selected in what is playing.
     * @param localFile what is playing is a file on the device, which can be sound only.
     * @param sabr what is playing is a SABR session, which a seek tears down and rebuilds.
     * @param alreadyRecovered this video already had its one recovery, so it never loops.
     */
    fun decide(
        watchedVideoId: String,
        currentVideoId: String?,
        firstFrameVideoId: String?,
        playing: Boolean,
        videoOff: Boolean,
        surfaceValid: Boolean,
        videoSelected: Boolean,
        localFile: Boolean,
        sabr: Boolean,
        alreadyRecovered: Boolean,
    ): Action =
        when {
            currentVideoId != watchedVideoId -> Action.NONE
            firstFrameVideoId == watchedVideoId -> Action.NONE
            alreadyRecovered || !playing || videoOff || !surfaceValid -> Action.NONE
            localFile -> if (videoSelected) Action.RESYNC else Action.NONE
            videoSelected && !sabr -> Action.RESYNC
            else -> Action.RELOAD
        }

    /**
     * Whether a surface detach takes the first-frame mark with it. A detach names the holder it is
     * for; one for a holder that is no longer the attached one is stale and leaves the surface that
     * is drawing alone, so it must not make the stage wait again for a frame that already came.
     */
    fun detachForgetsFrame(
        requested: Any?,
        attached: Any?,
    ): Boolean = attached != null && (requested == null || requested == attached)
}
