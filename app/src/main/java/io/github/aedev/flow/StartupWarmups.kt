package io.github.aedev.flow

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.utils.cipher.CipherDeobfuscator
import io.github.aedev.flow.utils.cipher.PipePipeNsigDecoder
import io.github.aedev.flow.utils.potoken.WebPoTokenSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The network warm-ups that only pay off when someone is about to watch: the n-decoder player id,
 * a missing visitor id, the PoToken WebView and the player script. They wait for the first activity,
 * so a process started in the background for a worker, a widget or the media controls skips them.
 */
internal class StartupWarmups(
    private val application: Application,
) {
    private val proxyApplied = CompletableDeferred<Unit>()
    private val identityRestored = CompletableDeferred<Unit>()

    /** The warm-ups wait for the first proxy application so they go through the proxy too. */
    fun onProxyApplied() {
        proxyApplied.complete(Unit)
    }

    fun onIdentityRestored() {
        identityRestored.complete(Unit)
    }

    fun startWithFirstActivity() {
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    application.unregisterActivityLifecycleCallbacks(this)
                    run(firstScreenDrawn(activity))
                }

                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    /**
     * Fork (Flow Ultra): completes once [activity] reports its first screen fully drawn. The PoToken
     * warm-up builds the process's first WebView, and Chromium starts up on the main thread: in run 140's
     * traces that took 474 ms there in the middle of the splash and held the app's first frame back.
     * Waiting for the drawn report moves that block behind a screen the user can already see.
     */
    private fun firstScreenDrawn(activity: Activity): CompletableDeferred<Unit> {
        val drawn = CompletableDeferred<Unit>()
        val reporter = (activity as? ComponentActivity)?.fullyDrawnReporter
        // Called at once when the screen has already reported.
        if (reporter == null) drawn.complete(Unit) else reporter.addOnReportDrawnListener { drawn.complete(Unit) }
        return drawn
    }

    private fun run(firstScreenDrawn: CompletableDeferred<Unit>) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // A start screen that never reports (Home with no feed yet, another start tab, a song opened
        // from a file manager) still gets the WebView warm-ups, this long after the activity started.
        val screenSettled = scope.launch { withTimeoutOrNull(FIRST_SCREEN_WAIT_MS) { firstScreenDrawn.await() } }
        scope.launch {
            proxyApplied.await()
            // Resolving the remote n-decoder player id is a round trip the first video would
            // otherwise pay on its path to first frame; it is persisted for 24 h.
            PipePipeNsigDecoder.warmUp()
        }
        scope.launch {
            identityRestored.await()
            // The X-Goog-Visitor-Id header keeps search from coming back empty on tablets and
            // fresh Android 16 installs (#223).
            if (YouTube.visitorData.isNullOrEmpty()) {
                YouTube
                    .visitorData()
                    .onSuccess { data -> if (!data.isNullOrEmpty()) YouTube.visitorData = data }
                    .onFailure { e -> Log.w(TAG, "visitorData fetch failed: ${e.message}") }
            }
            screenSettled.join()
            try {
                WebPoTokenSession.prewarm()
            } catch (e: Exception) {
                Log.w(TAG, "WebPoTokenSession prewarm failed: ${e.message}")
            }
            // A cold player script is a 3 MB download the first web-client extraction would wait on.
            CipherDeobfuscator.ensureSignatureTimestamp()
        }
    }

    private companion object {
        const val TAG = "StartupWarmups"
        const val FIRST_SCREEN_WAIT_MS = 5_000L
    }
}
