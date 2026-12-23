package io.github.aedev.flow.ui.screens.recognition

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.aedev.flow.data.recognition.RecognitionStatus
import kotlinx.coroutines.delay

private const val CONTINUOUS_COOLDOWN_MS = 8_000L

/**
 * The recognition screen's entry and retry effects. Fork: the entry clears an old result only the first time the
 * screen shows for a visit, so a rotation or a return from Search or History keeps the match; a continuous retry
 * turns the mic back on only while the screen is in front.
 */
@Composable
internal fun RecognitionEntryEffects(
    viewModel: RecognitionViewModel,
    autoStart: Boolean,
    status: RecognitionStatus,
    retries: Boolean,
    start: () -> Unit,
) {
    LaunchedEffect(Unit) {
        if (!viewModel.firstEntry()) return@LaunchedEffect
        viewModel.clearResultOnEnter()
        if (autoStart && status is RecognitionStatus.Ready) start()
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(status, retries) {
        // Each phone-audio run needs a fresh consent prompt, so only the mic retries on its own.
        if (retries && status is RecognitionStatus.NoMatch) {
            delay(CONTINUOUS_COOLDOWN_MS)
            lifecycle.withResumed { start() }
        }
    }
}
