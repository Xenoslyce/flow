// Adapted from Audile (https://github.com/AudileTeam/Audile), Copyright (C) 2023-2026 Aleksey Saenko, GPL-3.0-or-later.
package io.github.aedev.flow.data.recognition.provider

import io.github.aedev.flow.data.recognition.audio.PcmSlice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map

/**
 * Consumes samples in order and stops the capture at the first non-NoMatch result.
 * [onFirstSample] lets the caller move the UI from Listening to Processing.
 */
suspend fun recognizeUntilFirstMatch(
    samples: Flow<PcmSlice>,
    provider: RecognitionProvider,
    onFirstSample: suspend () -> Unit = {},
): RemoteResult {
    var first = true
    return samples
        .map { sample ->
            if (first) {
                first = false
                onFirstSample()
            }
            provider.recognize(sample)
        }.firstOrNull { it !is RemoteResult.NoMatch }
        ?: RemoteResult.NoMatch
}
