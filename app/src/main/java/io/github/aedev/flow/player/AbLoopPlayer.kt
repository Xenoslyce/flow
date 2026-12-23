package io.github.aedev.flow.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import io.github.aedev.flow.player.crossfade.TailAligner

/**
 * Plays an [AbLoop] in the music service, next to the player. A seek back to A rebuilds Android's
 * audio output, which leaves a short silence at every pass. So a loop long enough hands its last
 * moments to a tail player lined up beside the song (the one crossfade uses): the song seeks back
 * early while the tail plays on to B, and A comes in as the tail stops. Each pass measures how long
 * the seek took and plans the next one by it. A loop too short to line a tail up, a tail that won't
 * line up, or offloaded audio seeks back at B as before.
 */
internal class AbLoopPlayer(
    private val session: ExoPlayer,
    private val buildTail: () -> ExoPlayer,
    private val canHandOff: () -> Boolean,
) {
    private enum class Stage { OFF, WAITING, LINING_UP, TAIL_PLAYS }

    private val handler = Handler(Looper.getMainLooper())
    private var loop: AbLoop? = null
    private var stage = Stage.OFF
    private var tail: ExoPlayer? = null
    private var tailStarted = false

    /** A tail that failed to load once is not built again for this loop; B seeks back on its own. */
    private var tailBroken = false
    private var restartMs = AbLoopTiming.DEFAULT_RESTART_MS
    private var ownSeek = false
    private var seekAtMs = 0L
    private var seekTargetMs = 0L
    private var endMessage: PlayerMessage? = null
    private var lineUpMessage: PlayerMessage? = null
    private var tailEndMessage: PlayerMessage? = null

    private val aligner =
        TailAligner(
            session = session,
            handler = handler,
            tail = { tail },
            onTailStarted = { tailStarted = true },
            onAligned = { handOffWhenDue() },
            onGaveUp = { reason -> skipHandOff(reason) },
        )
    private val handOffStep = Runnable { handOff() }
    private val restartStep = Runnable { watchRestart() }

    private val listener =
        object : Player.Listener {
            override fun onMediaItemTransition(
                mediaItem: MediaItem?,
                reason: Int,
            ) {
                if (loop != null && mediaItem?.mediaId != loop?.videoId) set(null)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (ownSeek || reason != Player.DISCONTINUITY_REASON_SEEK) return
                val current = loop ?: return
                val end = current.endMs ?: return
                stopTail()
                // A seek past B lands back on A, as the loop always did.
                if (newPosition.positionMs >= end) seekBack(current.startMs) else rearm()
            }

            override fun onPlayWhenReadyChanged(
                playWhenReady: Boolean,
                reason: Int,
            ) {
                if (loop == null) return
                stopTail()
                if (playWhenReady) rearm()
            }

            // A call or another app's sound holds the song without pausing it; the tail must hold too.
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                if (loop == null) return
                stopTail()
                if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE && session.playWhenReady) rearm()
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (loop == null) return
                tail?.playbackParameters = playbackParameters
                stopTail()
                rearm()
            }
        }

    /** A tail still loading when the pass lines up starts once it can; one that fails is left out of this loop. */
    private val tailListener =
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && stage == Stage.LINING_UP && !tailStarted) aligner.startWhenLinedUp()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "the loop's tail failed to load; this loop seeks back at B", error)
                tailBroken = true
                if (stage == Stage.LINING_UP) stopTail()
            }
        }

    fun attach() = session.addListener(listener)

    /** Whether a loop is set: its seeks back to A are the loop's own, not the listener playing the song again. */
    val looping: Boolean get() = loop != null

    fun release() {
        set(null)
        session.removeListener(listener)
    }

    /** Starts [next] on the playing song, or stops the loop when it is null, has no B yet or is another song's. */
    fun set(next: AbLoop?) {
        stopTail()
        cancelSessionMessages()
        releaseTail()
        tailBroken = false
        stage = Stage.OFF
        loop = next?.takeIf { it.endMs != null && it.videoId == session.currentMediaItem?.mediaId }
        val current = loop ?: return
        val end = current.endMs ?: return
        stage = Stage.WAITING
        // B is set where the song is playing, so the first pass goes back to A right away.
        if (session.currentPosition >= end - AT_B_SLACK_MS) seekBack(current.startMs) else rearm()
    }

    /** Plans the next pass: a plain seek at B, and a tail waiting to line up when the loop has room. */
    private fun rearm() {
        cancelSessionMessages()
        aligner.cancel()
        handler.removeCallbacks(handOffStep)
        val current = loop ?: return
        val end = current.endMs ?: return
        val index = session.currentMediaItemIndex
        endMessage = sessionMessage(index, end) { atEnd() }
        stage = Stage.WAITING
        val speed = speed()
        if (tailBroken || !canHandOff() || !AbLoopTiming.seamless(current.startMs, end, speed, restartMs)) {
            releaseTail()
            return
        }
        val lineUp = AbLoopTiming.lineUpMs(end, restartMs, speed)
        if (session.currentPosition >= lineUp) return
        val player = tail ?: newTail() ?: return
        player.volume = 0f
        player.pause()
        player.seekTo(AbLoopTiming.tailWaitsAtMs(lineUp, aligner.headStartMs, speed))
        lineUpMessage = sessionMessage(index, lineUp) { lineUp() }
    }

    private fun lineUp() {
        val end = loop?.endMs ?: return
        val player = tail ?: return
        if (stage != Stage.WAITING || !session.playWhenReady) return
        val handOffAt = AbLoopTiming.handOffMs(end, restartMs, speed())
        aligner.reset(earliestHandOffMs = handOffAt - AbLoopTiming.SETTLE_BEFORE_HAND_OFF_MS, latestHandOffMs = handOffAt)
        stage = Stage.LINING_UP
        tailStarted = false
        if (player.playbackState == Player.STATE_READY) aligner.startWhenLinedUp()
    }

    /** Lined up: the tail drops its pull and the hand-off waits for its moment. */
    private fun handOffWhenDue() {
        val end = loop?.endMs ?: return
        val player = tail ?: return
        if (stage != Stage.LINING_UP) return
        val speed = speed()
        player.setPlaybackSpeed(speed)
        val waitMs = ((AbLoopTiming.handOffMs(end, restartMs, speed) - session.currentPosition) / speed).toLong()
        if (waitMs > 0) handler.postDelayed(handOffStep, waitMs) else handOff()
    }

    private fun handOff() {
        val current = loop ?: return
        val end = current.endMs ?: return
        val player = tail ?: return
        if (stage != Stage.LINING_UP || !session.isPlaying) return skipHandOff("the song stopped before the hand-off")
        val target = AbLoopTiming.seekTargetMs(current.startMs, end, session.currentPosition, restartMs, speed())
        player.volume = session.volume
        tailEndMessage =
            player
                .createMessage { _, _ -> silenceTail() }
                .setLooper(Looper.getMainLooper())
                .setPosition(0, end)
                .setDeleteAfterDelivery(true)
                .send()
        stage = Stage.TAIL_PLAYS
        endMessage?.cancel()
        endMessage = null
        seekAtMs = SystemClock.elapsedRealtime()
        seekTargetMs = target
        seek(target)
        handler.postDelayed(restartStep, RESTART_STEP_MS)
    }

    /** Waits for A to be heard, learns how long that took, and plans the next pass. */
    private fun watchRestart() {
        if (stage != Stage.TAIL_PLAYS) return
        val now = SystemClock.elapsedRealtime()
        val position = session.currentPosition
        when {
            session.isPlaying && position > seekTargetMs -> {
                val measured = AbLoopTiming.measuredRestartMs(seekAtMs, now, position, seekTargetMs, speed())
                restartMs = AbLoopTiming.learnedRestartMs(restartMs, measured)
                Log.d(TAG, "A came back ${measured}ms after the seek; next pass plans ${restartMs}ms")
                endTailPass()
                rearm()
            }

            now - seekAtMs > RESTART_GIVE_UP_MS -> {
                endTailPass()
                rearm()
            }

            else -> {
                handler.postDelayed(restartStep, RESTART_STEP_MS)
            }
        }
    }

    private fun atEnd() {
        val current = loop ?: return
        if (stage == Stage.TAIL_PLAYS) return
        stopTail()
        seekBack(current.startMs)
    }

    private fun skipHandOff(reason: String) {
        Log.d(TAG, "no hand-off this pass: $reason")
        stopTail()
    }

    private fun seekBack(startMs: Long) {
        seek(startMs)
        rearm()
    }

    private fun seek(positionMs: Long) {
        ownSeek = true
        try {
            session.seekTo(positionMs)
        } finally {
            ownSeek = false
        }
    }

    /** Takes the tail out of the pass; the plain seek at B stays armed. */
    private fun stopTail() {
        aligner.cancel()
        handler.removeCallbacks(handOffStep)
        handler.removeCallbacks(restartStep)
        lineUpMessage?.cancel()
        lineUpMessage = null
        endTailPass()
        if (stage != Stage.OFF) stage = Stage.WAITING
    }

    /** Stops the tail where it is; A, or a pause, has taken over from it. */
    private fun endTailPass() {
        tailEndMessage?.cancel()
        tailEndMessage = null
        silenceTail()
    }

    private fun silenceTail() {
        tail?.let {
            it.volume = 0f
            it.pause()
            it.setPlaybackSpeed(speed())
        }
    }

    private fun newTail(): ExoPlayer? {
        val item = session.currentMediaItem ?: return null
        return buildTail().also {
            it.addListener(tailListener)
            it.volume = 0f
            it.playbackParameters = session.playbackParameters
            it.setMediaItem(item)
            it.prepare()
            tail = it
        }
    }

    private fun releaseTail() {
        tail?.release()
        tail = null
    }

    private fun cancelSessionMessages() {
        endMessage?.cancel()
        endMessage = null
        lineUpMessage?.cancel()
        lineUpMessage = null
    }

    private fun sessionMessage(
        index: Int,
        positionMs: Long,
        action: () -> Unit,
    ): PlayerMessage =
        session
            .createMessage { _, _ -> action() }
            .setLooper(Looper.getMainLooper())
            .setPosition(index, positionMs.coerceAtLeast(0L))
            .setDeleteAfterDelivery(true)
            .send()

    private fun speed(): Float = session.playbackParameters.speed

    private companion object {
        const val TAG = "AbLoopPlayer"

        /** B is taken from the app's view of the position, which can trail the player by this much. */
        const val AT_B_SLACK_MS = 30L
        const val RESTART_STEP_MS = 5L
        const val RESTART_GIVE_UP_MS = 2_000L
    }
}
