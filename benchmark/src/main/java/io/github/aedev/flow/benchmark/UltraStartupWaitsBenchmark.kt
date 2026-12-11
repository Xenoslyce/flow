package io.github.aedev.flow.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): what a cold start waits on. The platform splash
 * holds until the first real screen is known, so the time to first display is mostly that hold.
 * This reads the sections the app marks (UltraTrace) inside it: the application's onCreate in parts,
 * then, from the activity being made, the stored theme, the app lock and the start screen's own
 * waits, next to the platform's binding of the application and the activity's start.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class UltraStartupWaitsBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartupWaits() {
        val targetPackage =
            InstrumentationRegistry.getArguments().getString("targetAppId")
                ?: error("targetAppId instrumentation argument was not supplied")
        rule.measureRepeated(
            packageName = targetPackage,
            metrics = listOf(StartupTimingMetric()) + SECTIONS.map { TraceSectionMetric(it, TraceSectionMetric.Mode.First, it) },
            compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
            startupMode = StartupMode.COLD,
            iterations = ITERATIONS,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait { it.putExtra(NavigationJourneys.BYPASS_ONBOARDING, true) }
            device.wait(Until.hasObject(By.res("home_feed")), HOME_WAIT_MS)
        }
    }

    private companion object {
        const val ITERATIONS = 5
        const val HOME_WAIT_MS = 5_000L

        // The platform's sections, then the app's own (UltraTrace), in the order a cold start meets them.
        val SECTIONS =
            listOf(
                "bindApplication",
                "app.inject",
                "app.installs",
                "app.discord",
                "app.crash",
                "app.decoders",
                "app.channels",
                "app.background",
                "activityStart",
                "main.inject",
                "start.theme",
                "start.lock",
                "start.slice",
                "start.catchUp",
                "start.deepFlow",
                "start.splashHold",
            )
    }
}
