package io.github.aedev.flow.ui.startup

import android.app.Activity
import android.os.Build
import android.os.SystemClock
import androidx.core.splashscreen.SplashScreen
import io.github.aedev.flow.utils.UltraTrace

private const val MAX_HOLD_MS = 2_500L

/**
 * The platform splash, held until the first real screen can be drawn, so a cold start goes from the
 * splash straight to content with no blank frame between. The system plays its own exit: a custom
 * exit listener makes Android hand the splash to the app's main thread, which is still busy with
 * startup, and kept the splash up for seconds longer on device. [MAX_HOLD_MS] caps the hold so a
 * stalled start can never keep the app hidden.
 */
class SplashController(
    private val activity: Activity,
) {
    // Fork (Flow Ultra): where the splash's wait goes, for the startup benchmarks.
    private val hold = UltraTrace.begin(UltraTrace.SPLASH_HOLD)
    private val toTheme = UltraTrace.begin(UltraTrace.THEME_KNOWN)
    private val toLock = UltraTrace.begin(UltraTrace.LOCK_KNOWN)

    @Volatile
    var contentReady: Boolean = false
        set(value) {
            field = value
            releaseIfReady()
        }

    // Fork (Flow Ultra): the app composes behind the splash while the app lock's setting is still
    // being read, so the splash also waits for the lock to be known before it lets go.
    @Volatile
    private var lockReady = false

    private val startedAt = SystemClock.uptimeMillis()

    fun install(splash: SplashScreen) {
        splash.setKeepOnScreenCondition { !(contentReady && lockReady) && SystemClock.uptimeMillis() - startedAt < MAX_HOLD_MS }
    }

    fun themeKnown() = toTheme.end()

    fun lockKnown() {
        toLock.end()
        lockReady = true
        releaseIfReady()
    }

    private fun releaseIfReady() {
        if (contentReady && lockReady) hold.end()
    }

    /** Opens the next launch on [tone] with the art of [iconSuffix]; Android 13 and later only. */
    fun rememberTheme(
        tone: SplashTone,
        iconSuffix: String,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.splashScreen.setSplashScreenTheme(splashThemeFor(iconSuffix, tone))
        }
    }
}
