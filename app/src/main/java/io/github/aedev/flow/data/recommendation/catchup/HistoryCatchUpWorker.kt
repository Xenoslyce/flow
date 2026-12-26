package io.github.aedev.flow.data.recommendation.catchup

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** What the worker needs from the app graph; WorkManager creates it, not Hilt. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface HistoryCatchUpEntryPoint {
    fun historyCatchUp(): HistoryCatchUp
}

/**
 * Fork (Milestone 2): runs [HistoryCatchUp] about every 15 minutes (WorkManager's shortest period) while the phone is
 * on Wi-Fi and its battery isn't low, whether or not anything is playing. It stops scheduling itself once both models
 * are off.
 */
class HistoryCatchUpWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val catchUp = EntryPointAccessors.fromApplication(applicationContext, HistoryCatchUpEntryPoint::class.java).historyCatchUp()
        try {
            if (!catchUp.run()) cancel(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "History catch-up failed", e)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "HistoryCatchUp"
        private const val WORK_NAME = "history_catch_up"
        private const val PERIOD_MINUTES = 15L

        /** Starts the catch-up's schedule if it isn't running already; called when either model comes on. */
        fun schedule(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<HistoryCatchUpWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.UNMETERED)
                            .setRequiresBatteryNotLow(true)
                            .build(),
                    ).build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }.onFailure { Log.w(TAG, "History catch-up not scheduled", it) }
        }

        fun cancel(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }
        }
    }
}
