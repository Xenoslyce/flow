package io.github.aedev.flow.player.analytics

import android.os.SystemClock
import android.util.Log
import io.github.aedev.flow.player.error.PlayerDiagnostics
import java.util.concurrent.ConcurrentHashMap

/**
 * Splits a regular video's tap-to-first-frame into its legs: resolving streams, then prepare to the
 * first frame. The Shorts pool has its own [io.github.aedev.flow.player.shorts.ShortsStartupTrace].
 */
object VideoStartupTrace {
    private const val TAG = "VideoStartup"

    private val requestedAt = ConcurrentHashMap<String, Long>()
    private val resolvedAt = ConcurrentHashMap<String, Long>()
    private val preparedAt = ConcurrentHashMap<String, Long>()

    /** One video's legs from tap to first frame; a leg not seen for that video is null. */
    data class Legs(
        val videoId: String,
        val totalMs: Long,
        val resolveMs: Long?,
        val prepareToFrameMs: Long?,
    )

    /** The last video that reached its first frame, kept so Stats for nerds can show it. */
    @Volatile
    var last: Legs? = null
        private set

    fun onRequested(videoId: String) {
        requestedAt[videoId] = now()
        resolvedAt.remove(videoId)
        preparedAt.remove(videoId)
    }

    fun onResolved(videoId: String) {
        resolvedAt.putIfAbsent(videoId, now())
    }

    fun onPrepared(videoId: String?) {
        val id = videoId ?: return
        if (requestedAt.containsKey(id)) preparedAt.putIfAbsent(id, now())
    }

    fun onFirstFrame(videoId: String?) {
        val id = videoId ?: return
        val requested = requestedAt.remove(id) ?: return
        val resolved = resolvedAt.remove(id)
        val prepared = preparedAt.remove(id)
        val at = now()
        val legs = Legs(id, at - requested, resolved?.let { it - requested }, prepared?.let { at - it })
        last = legs
        report(
            "$id FIRST FRAME total=${legs.totalMs}ms resolve=${legs.resolveMs ?: -1}ms " +
                "prepareToFrame=${legs.prepareToFrameMs ?: -1}ms",
        )
    }

    private fun report(message: String) {
        Log.w(TAG, message)
        PlayerDiagnostics.logWarning(TAG, message)
    }

    private fun now(): Long = SystemClock.elapsedRealtime()
}
