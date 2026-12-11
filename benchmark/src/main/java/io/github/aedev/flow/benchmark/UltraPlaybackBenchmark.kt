package io.github.aedev.flow.benchmark

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): tap to audio and the library scan, from a cold
 * start that opens a song file the way a file manager does. It reads the sections the app marks:
 * the whole wait, the player's part of it, the queue around the file and the media store read.
 *
 * It plays the first song the media store lists, so a phone needs nothing pushed; scripts/ultra/bench.sh
 * fills an emulator with silent files first. With no song on the device it is skipped.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class UltraPlaybackBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldOpenSongToAudio() {
        val targetPackage =
            InstrumentationRegistry.getArguments().getString("targetAppId")
                ?: error("targetAppId instrumentation argument was not supplied")
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.executeShellCommand("pm grant $targetPackage $AUDIO_PERMISSION")
        val song = firstSong(device)
        assumeTrue("No song in the media store to open", song != null)
        val open =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(song, "audio/*")
                .setPackage(targetPackage)
                .putExtra(NavigationJourneys.BYPASS_ONBOARDING, true)
        rule.measureRepeated(
            packageName = targetPackage,
            metrics = SECTIONS.map { TraceSectionMetric(it, TraceSectionMetric.Mode.First) },
            compilationMode = CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require),
            startupMode = StartupMode.COLD,
            iterations = ITERATIONS,
            setupBlock = { pressHome() },
        ) {
            startActivityAndWait(open)
            // The song has to start inside this wait for its sections to close.
            Thread.sleep(PLAY_WAIT_MS)
        }
    }

    /**
     * The lowest media store id among songs, read through the shell so the test needs no access of its own.
     * No --sort: the shell call passes no quotes, so a quoted sort order reached `content` as two broken
     * arguments, the query failed and the test was skipped as if the device had no song.
     */
    private fun firstSong(device: UiDevice): Uri? =
        device
            .executeShellCommand("content query --uri $AUDIO_URI --projection _id")
            .lineSequence()
            .mapNotNull {
                ID
                    .find(it)
                    ?.groupValues
                    ?.get(1)
                    ?.toLongOrNull()
            }.minOrNull()
            ?.let { Uri.parse("$AUDIO_URI/$it") }

    private companion object {
        const val ITERATIONS = 5
        const val PLAY_WAIT_MS = 6_000L
        const val AUDIO_URI = "content://media/external/audio/media"
        val ID = Regex("""_id=(\d+)""")
        val AUDIO_PERMISSION =
            if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"

        // The names UltraTrace gives these sections in the app.
        val SECTIONS = listOf("music.tapToAudio", "music.startToAudio", "local.openFile", "local.read")
    }
}
