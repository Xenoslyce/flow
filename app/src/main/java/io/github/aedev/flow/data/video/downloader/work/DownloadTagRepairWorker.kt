package io.github.aedev.flow.data.video.downloader.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

/**
 * Writes the fixes the viewer agreed to on the repair screen. It runs from the user's own action, so
 * it needs no network, battery or storage constraint beyond the space check each file makes, and it
 * keeps going across a process kill: a file already tagged is written as unchanged on the next run.
 */
class DownloadTagRepairWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun store(): DownloadTagRepairStore

        fun repairer(): DownloadTagRepairer
    }

    private val dependencies by lazy { EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java) }

    override suspend fun doWork(): Result {
        val candidates =
            try {
                dependencies.store().scan().toWrite
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Repair scan failed", e)
                return Result.failure(workDataOf(KEY_ERROR to (e.message ?: "scan failed")))
            }
        setProgress(workDataOf(KEY_DONE to 0, KEY_TOTAL to minOf(candidates.size, DownloadTagRepairer.MAX_FILES)))
        val result =
            try {
                dependencies.repairer().repair(candidates) { done, total ->
                    setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to total))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Repair failed", e)
                return Result.failure(workDataOf(KEY_ERROR to (e.message ?: "repair failed")))
            }
        val output =
            workDataOf(
                KEY_DONE to result.total,
                KEY_TOTAL to result.total,
                KEY_TAGGED to result.written,
                KEY_UNCHANGED to result.unchanged,
                KEY_UNSUPPORTED to result.unsupported,
                KEY_FAILED to result.failed,
            )
        return if (result.hasFailure) Result.failure(output) else Result.success(output)
    }

    companion object {
        const val UNIQUE_NAME = "flow_download_tag_repair"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_TAGGED = "tagged"
        const val KEY_UNCHANGED = "unchanged"
        const val KEY_UNSUPPORTED = "unsupported"
        const val KEY_FAILED = "failed"
        const val KEY_ERROR = "error"

        /** Starts a repair, replacing one that is still waiting so the newest confirmed list wins. */
        fun start(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<DownloadTagRepairWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, androidx.work.ExistingWorkPolicy.REPLACE, request)
        }
    }
}

private const val TAG = "DownloadTagRepairWorker"
