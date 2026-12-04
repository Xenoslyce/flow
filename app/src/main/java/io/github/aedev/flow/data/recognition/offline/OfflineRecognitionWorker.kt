package io.github.aedev.flow.data.recognition.offline

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.data.recognition.MusicRecognitionRepository
import io.github.aedev.flow.data.recognition.RecognitionHistoryRepository
import io.github.aedev.flow.utils.NetworkConnectivityObserver
import io.github.aedev.flow.utils.NetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.TimeUnit

/** Drains the offline queue only when the network can actually reach the internet. */
class OfflineRecognitionWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun queue(): OfflineRecognitionQueueStore

        fun hooks(): OfflineRecognitionHookRegistry

        /** Constructing the repository binds the process-local recognition hook. */
        fun repository(): MusicRecognitionRepository

        fun recognitionHistory(): RecognitionHistoryRepository
    }

    private val dependencies by lazy {
        EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
    }

    override suspend fun doWork(): Result {
        if (!awaitOnline()) return Result.retry()
        val queue = dependencies.queue()
        dependencies.repository()
        val hooks = dependencies.hooks()
        if (!hooks.isBound) {
            Log.w(TAG, "No offline recognition hook is bound")
            return Result.retry()
        }
        val history = dependencies.recognitionHistory()

        suspend fun discard(pending: PendingRecognition) {
            queue.remove(pending.id)
            File(pending.path).delete()
        }

        var retry = false
        while (!retry) {
            val pending = queue.next() ?: break
            if (!File(pending.path).isFile) {
                queue.remove(pending.id)
                continue
            }
            val outcome =
                try {
                    hooks.recognize(pending)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    OfflineRecognitionOutcome.Failure(message = e.message)
                }
            when (outcome) {
                is OfflineRecognitionOutcome.Success -> {
                    // The match lands in recognition history, where the song can be played or opened.
                    history.save(outcome.result)
                    discard(pending)
                }

                OfflineRecognitionOutcome.NoMatch -> {
                    discard(pending)
                }

                is OfflineRecognitionOutcome.Failure -> {
                    if (!outcome.retryable) {
                        discard(pending)
                        continue
                    }
                    if (queue.recordAttempt(pending.id) >= OfflineRecognitionQueueStore.MAX_ATTEMPTS) {
                        discard(pending)
                    }
                    retry = true
                }
            }
        }
        return if (retry) Result.retry() else Result.success()
    }

    private suspend fun awaitOnline(): Boolean {
        if (NetworkState.isOnline(applicationContext)) return true
        return runCatching {
            withTimeoutOrNull(CONNECTIVITY_WAIT_MS) {
                NetworkConnectivityObserver(applicationContext).observeConnectivity().first { it }
            } ?: false
        }.getOrDefault(false)
    }

    companion object {
        const val UNIQUE_NAME = "fork_offline_recognition_flush"
        private const val TAG = "OfflineRecognitionWorker"
        private const val BACKOFF_MINUTES = 5L
        private const val CONNECTIVITY_WAIT_MS = 30_000L

        fun enqueue(context: Context) {
            val work =
                OneTimeWorkRequestBuilder<OfflineRecognitionWorker>()
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                    ).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                    .build()
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }
}
