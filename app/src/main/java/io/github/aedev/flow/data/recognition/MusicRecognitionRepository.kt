package io.github.aedev.flow.data.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.recognition.audio.PcmCapture
import io.github.aedev.flow.data.recognition.audio.RecognitionAudioSource
import io.github.aedev.flow.data.recognition.provider.RemoteResult
import io.github.aedev.flow.data.recognition.provider.ShazamProvider
import io.github.aedev.flow.data.recognition.provider.recognizeUntilFirstMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

// Music recognizer is built based on Metrolist's implementation, view https://github.com/MetrolistGroup/Metrolist

/**
 * Orchestrates one recognition: record → resample → fingerprint → query Shazam.
 * Owns the shared [status] so the screen reflects progress in real time.
 */
@Singleton
class MusicRecognitionRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val pcmCapture: PcmCapture,
        private val shazamProvider: ShazamProvider,
    ) {
        private val _status = MutableStateFlow<RecognitionStatus>(RecognitionStatus.Ready)
        val status: StateFlow<RecognitionStatus> = _status.asStateFlow()

        fun hasRecordPermission(): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        fun reset() {
            _status.value = RecognitionStatus.Ready
        }

        /** Publishes an enriched copy of the last success after the result was already shown. */
        fun publishSuccess(result: RecognitionResult) {
            if (_status.value is RecognitionStatus.Success) _status.value = RecognitionStatus.Success(result)
        }

        suspend fun recognize(source: RecognitionAudioSource = RecognitionAudioSource.Microphone): RecognitionStatus =
            withContext(Dispatchers.IO) {
                if (source is RecognitionAudioSource.Microphone && !hasRecordPermission()) {
                    return@withContext RecognitionStatus
                        .Error(context.getString(R.string.recognition_mic_required))
                        .also { _status.value = it }
                }

                _status.value = RecognitionStatus.Listening
                try {
                    val remote =
                        recognizeUntilFirstMatch(
                            samples = pcmCapture.capture(shazamProvider.scheme, source),
                            provider = shazamProvider,
                            onFirstSample = { _status.value = RecognitionStatus.Processing },
                        )
                    when (remote) {
                        is RemoteResult.Success -> {
                            _status.value = RecognitionStatus.Success(remote.result)
                        }

                        RemoteResult.NoMatch -> {
                            _status.value =
                                RecognitionStatus.NoMatch(context.getString(R.string.recognition_no_match_hint))
                        }

                        is RemoteResult.Error -> {
                            _status.value = RecognitionStatus.Error(mapError(remote))
                        }
                    }
                    _status.value
                } catch (ce: CancellationException) {
                    _status.value = RecognitionStatus.Ready
                    throw ce
                } catch (e: Exception) {
                    fail(e.message ?: "Recognition failed. Try again.")
                }
            }

        private fun fail(message: String): RecognitionStatus = RecognitionStatus.Error(message).also { _status.value = it }

        private fun mapError(error: RemoteResult.Error): String =
            when (error) {
                RemoteResult.Error.BadConnection -> {
                    context.getString(R.string.recognition_offline)
                }

                RemoteResult.Error.LimitReached -> {
                    context.getString(R.string.recognition_busy)
                }

                RemoteResult.Error.BadKey -> {
                    context.getString(R.string.recognition_error)
                }

                is RemoteResult.Error.Http -> {
                    if (error.code in 500..599) {
                        context.getString(R.string.recognition_service_unavailable)
                    } else {
                        context.getString(R.string.recognition_error_code, error.code)
                    }
                }

                is RemoteResult.Error.Other -> {
                    error.cause?.message ?: context.getString(R.string.recognition_error)
                }
            }
    }
