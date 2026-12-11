package io.github.aedev.flow.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): the app's memory from a cold start to Home
 * sitting idle, the peak and where it settles. Idle matters as much as the peak: memory that
 * keeps growing while nothing happens is work nobody sees.
 *
 * Run with scripts/ultra/bench.sh device.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class UltraMemoryBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartToIdleHome() {
        val targetPackage =
            InstrumentationRegistry.getArguments().getString("targetAppId")
                ?: error("targetAppId instrumentation argument was not supplied")
        rule.measureRepeated(
            packageName = targetPackage,
            metrics =
                listOf(
                    MemoryUsageMetric(MemoryUsageMetric.Mode.Max, SUB_METRICS),
                    MemoryUsageMetric(MemoryUsageMetric.Mode.Last, SUB_METRICS),
                ),
            compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
            startupMode = StartupMode.COLD,
            iterations = ITERATIONS,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait { it.putExtra(NavigationJourneys.BYPASS_ONBOARDING, true) }
            device.wait(Until.hasObject(By.res("home_feed")), FIND_TIMEOUT_MS)
            // Home left alone: the settled number is read at the end of this wait.
            Thread.sleep(IDLE_MS)
        }
    }

    private companion object {
        const val ITERATIONS = 5
        const val FIND_TIMEOUT_MS = 10_000L
        const val IDLE_MS = 5_000L
        val SUB_METRICS =
            listOf(
                MemoryUsageMetric.SubMetric.HeapSize,
                MemoryUsageMetric.SubMetric.RssAnon,
                MemoryUsageMetric.SubMetric.RssFile,
            )
    }
}
