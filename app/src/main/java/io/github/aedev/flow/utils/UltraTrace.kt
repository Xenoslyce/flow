package io.github.aedev.flow.utils

import androidx.tracing.Trace
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): the trace sections the device benchmarks read.
 * Each is an async section, since it starts and ends on different threads or frames. Tracing that is
 * off makes each call a cheap no-op, so these stay in release builds, as the startup sections do.
 */
object UltraTrace {
    /** From the app handling an opened audio file to the first moment that song plays. */
    const val TAP_TO_AUDIO = "music.tapToAudio"

    /** From the player being asked for a song to the first moment it plays. */
    const val START_TO_AUDIO = "music.startToAudio"

    /** Reading the library and building the queue around an opened file. */
    const val OPEN_FILE = "local.openFile"

    /** The media store read behind the local library. */
    const val LOCAL_READ = "local.read"

    /** Reading the embedded tags the media store left out. */
    const val LOCAL_TAGS = "local.tags"

    /** Building everything the application has injected, in its onCreate. */
    const val APP_INJECT = "app.inject"

    /** Building everything the main activity has injected, in its onCreate. */
    const val MAIN_INJECT = "main.inject"

    /** The application's onCreate after injection, in parts (each a plain section on the main thread). */
    const val APP_INSTALLS = "app.installs"
    const val APP_DISCORD = "app.discord"
    const val APP_CRASH = "app.crash"
    const val APP_DECODERS = "app.decoders"
    const val APP_CHANNELS = "app.channels"
    const val APP_BACKGROUND = "app.background"

    /** From the main activity being made to the first real screen being known, while the splash holds. */
    const val SPLASH_HOLD = "start.splashHold"

    /** From the main activity being made to the stored theme being read. */
    const val THEME_KNOWN = "start.theme"

    /** From the main activity being made to the app lock's state being known. */
    const val LOCK_KNOWN = "start.lock"

    /** The start screen's waits: a pending profile slice, a linked device's catch-up, Deep Flow. */
    const val START_SLICE = "start.slice"
    const val START_CATCH_UP = "start.catchUp"
    const val START_DEEP_FLOW = "start.deepFlow"

    private val cookies = AtomicInteger()
    private val tap = AtomicReference<Span?>()

    fun begin(section: String): Span = Span(section, cookies.incrementAndGet()).also { Trace.beginAsyncSection(section, it.cookie) }

    /** An opened file starts the wait a person feels; a newer one replaces an older one that never played. */
    fun tapped() {
        tap.getAndSet(begin(TAP_TO_AUDIO))?.end()
    }

    /** Audio started, which ends the wait an opened file began. */
    fun heard() {
        tap.getAndSet(null)?.end()
    }

    class Span internal constructor(
        private val section: String,
        internal val cookie: Int,
    ) {
        private var ended = false

        fun end() {
            if (ended) return
            ended = true
            Trace.endAsyncSection(section, cookie)
        }
    }
}
