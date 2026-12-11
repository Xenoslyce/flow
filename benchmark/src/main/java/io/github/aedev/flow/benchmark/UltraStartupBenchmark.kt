package io.github.aedev.flow.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupMode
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
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): where a cold start's time goes. It starts the
 * app the way [StartupBenchmark.coldStartup] does and reads the sections Android itself marks in
 * the app's process: binding the application (its onCreate and every content provider), creating
 * and resuming the activity, and the first frame; and the two the app adds inside them, where Hilt
 * builds what the application and the activity have injected.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class UltraStartupBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartupBreakdown() {
        val targetPackage =
            InstrumentationRegistry.getArguments().getString("targetAppId")
                ?: error("targetAppId instrumentation argument was not supplied")
        rule.measureRepeated(
            packageName = targetPackage,
            metrics = SECTIONS.map { (label, name) -> TraceSectionMetric(name, TraceSectionMetric.Mode.First, label) },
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

        // Label to the name Android gives the section; a name may end in % to match a suffix.
        val SECTIONS =
            listOf(
                "bindApplication" to "bindApplication",
                "activityStart" to "activityStart",
                "activityResume" to "activityResume",
                "firstFrame" to "Choreographer#doFrame%",
                // The two the app marks (UltraTrace): Hilt building what each injects.
                "appInject" to "app.inject",
                "mainInject" to "main.inject",
            )
    }
}
