package io.github.aedev.flow.data.recognition.provider

import io.github.aedev.flow.data.recognition.RecognitionResult
import io.github.aedev.flow.data.recognition.audio.PcmSlice
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UntilFirstMatchTest {
    private val result =
        RecognitionResult(
            trackId = "id",
            title = "Title",
            artist = "Artist",
        )

    @Test
    fun stopsAtFirstSuccess() =
        runTest {
            val provider = FakeProvider(RemoteResult.NoMatch, RemoteResult.Success(result), RemoteResult.NoMatch)
            val outcome = recognizeUntilFirstMatch(flowOf(slice(), slice(), slice()), provider)
            assertEquals(RemoteResult.Success(result), outcome)
            assertEquals(2, provider.calls)
        }

    @Test
    fun keepsGoingThroughNoMatch() =
        runTest {
            val provider = FakeProvider(RemoteResult.NoMatch, RemoteResult.NoMatch, RemoteResult.Success(result))
            val outcome = recognizeUntilFirstMatch(flowOf(slice(), slice(), slice()), provider)
            assertEquals(RemoteResult.Success(result), outcome)
            assertEquals(3, provider.calls)
        }

    @Test
    fun reportsNoMatchWhenEverySampleFails() =
        runTest {
            val provider = FakeProvider(RemoteResult.NoMatch, RemoteResult.NoMatch)
            val outcome = recognizeUntilFirstMatch(flowOf(slice(), slice()), provider)
            assertEquals(RemoteResult.NoMatch, outcome)
            assertEquals(2, provider.calls)
        }

    @Test
    fun retriesBadConnectionsAtMostTwice() =
        runTest {
            val provider =
                FakeProvider(
                    RemoteResult.Error.BadConnection,
                    RemoteResult.Error.BadConnection,
                    RemoteResult.Success(result),
                )
            val outcome = recognizeUntilFirstMatch(flowOf(slice()), provider)
            assertEquals(RemoteResult.Success(result), outcome)
            assertEquals(3, provider.calls)
        }

    @Test
    fun retriesServerErrorsButNotClientErrors() =
        runTest {
            val serverError = FakeProvider(RemoteResult.Error.Http(500), RemoteResult.Success(result))
            assertEquals(RemoteResult.Success(result), recognizeUntilFirstMatch(flowOf(slice()), serverError))
            assertEquals(2, serverError.calls)

            val clientError = FakeProvider(RemoteResult.Error.Http(400), RemoteResult.Success(result))
            assertEquals(RemoteResult.Error.Http(400), recognizeUntilFirstMatch(flowOf(slice()), clientError))
            assertEquals(1, clientError.calls)
        }

    private fun slice() =
        PcmSlice(
            data = ByteArray(2),
            startMs = 0L,
            durationMs = 3000L,
            sampleRate = 44100,
            pcmEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT,
        )

    private class FakeProvider(
        private val results: List<RemoteResult>,
    ) : RecognitionProvider {
        constructor(vararg results: RemoteResult) : this(results.toList())

        override val id: RecognitionProviderId = RecognitionProviderId.SHAZAM
        override val scheme: RecordingScheme = RecordingScheme.shazam()
        var calls = 0

        override suspend fun recognize(sample: PcmSlice): RemoteResult = results[calls++]
    }
}
