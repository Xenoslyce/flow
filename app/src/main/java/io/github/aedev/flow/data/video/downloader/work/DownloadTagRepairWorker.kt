package io.github.aedev.flow.data.video.downloader.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import kotlinx.coroutines.CancellationException

/**
 * Runs the repair the viewer agreed to on the repair page, off the main thread, as a foreground
 * job with a progress notification that has a Cancel button (OMEGA 9.5, 9.15). Flow takes no wake
 * lock of its own: the system keeps the device awake for this job only while it runs.
 *
 * A process killed mid-run is started again by WorkManager with the same choice. The run plans
 * afresh, so a file already tagged, a title already found or a file already recorded is not done
 * twice, and a half-written copy beside a file never replaced it (see [DownloadTagRepairer.write]).
 */
class DownloadTagRepairWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun runner(): DownloadRepairRunner

        fun notifier(): DownloadNotifier
    }

    private val dependencies by lazy { EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java) }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(RepairProgress(RepairTier.ADOPT, 0, 0))

    override suspend fun doWork(): Result {
        val choice =
            RepairChoice(
                adopt = inputData.getInt(KEY_ADOPT, 0),
                joined = inputData.getInt(KEY_JOINED, 0),
                lookups = inputData.getInt(KEY_LOOKUPS, 0),
                retag = inputData.getInt(KEY_RETAG, 0),
                redownload = inputData.getInt(KEY_REDOWNLOAD, 0),
                dryRun = BuildConfig.DEBUG && inputData.getBoolean(KEY_DRY_RUN, false),
            )
        dependencies.notifier().createChannel()
        runInForeground(RepairProgress(RepairTier.ADOPT, 0, 0))
        var shown: RepairProgress? = null
        val outcome =
            try {
                dependencies.runner().run(choice) { progress ->
                    setProgress(progressData(progress))
                    // Only a new tier or a new whole step is posted, well under the update rate limit.
                    if (progress.tier != shown?.tier || progress.done != shown?.done) {
                        shown = progress
                        runInForeground(progress)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Repair failed", e)
                return Result.failure(workDataOf(KEY_ERROR to (e.message ?: "repair failed")))
            }
        val output = outputData(outcome)
        return if (outcome.retag.hasFailure) Result.failure(output) else Result.success(output)
    }

    private suspend fun runInForeground(progress: RepairProgress) {
        try {
            setForeground(foregroundInfo(progress))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Repair runs without a foreground notification", e)
        }
    }

    private fun foregroundInfo(progress: RepairProgress): ForegroundInfo {
        val context = applicationContext
        val notification =
            NotificationCompat
                .Builder(context, DownloadNotifier.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(context.getString(R.string.local_repair_notification_title))
                .setContentText(context.getString(progress.tier.notificationText))
                .setProgress(progress.total, progress.done, progress.total == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .addAction(0, context.getString(R.string.action_cancel), WorkManager.getInstance(context).createCancelPendingIntent(id))
                .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val UNIQUE_NAME = "flow_download_tag_repair"
        const val KEY_TIER = "tier"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_ADOPTED = "adopted"
        const val KEY_JOINED = "joined"
        const val KEY_ANSWERED = "answered"
        const val KEY_UNANSWERED = "unanswered"
        const val KEY_REQUESTS = "requests"
        const val KEY_TAGGED = "tagged"
        const val KEY_UNCHANGED = "unchanged"
        const val KEY_UNSUPPORTED = "unsupported"
        const val KEY_FAILED = "failed"
        const val KEY_QUEUED = "queued"
        const val KEY_FILES = "files"
        const val KEY_DRY_RUN = "dry_run"
        const val KEY_ERROR = "error"
        private const val KEY_ADOPT = "adopt"
        private const val KEY_LOOKUPS = "lookups"
        private const val KEY_RETAG = "retag"
        private const val KEY_REDOWNLOAD = "redownload"
        private const val NOTIFICATION_ID = 726

        /** The most file lines the finished page lists, failures first; WorkManager caps its output at 10 KB. */
        const val MAX_FILE_LINES = 40
        private const val MAX_NAME_LENGTH = 80

        /** Starts the repair the viewer confirmed, replacing one still waiting so the newest choice wins. */
        fun start(
            context: Context,
            choice: RepairChoice,
        ) {
            val input =
                workDataOf(
                    KEY_ADOPT to choice.adopt,
                    KEY_JOINED to choice.joined,
                    KEY_LOOKUPS to choice.lookups,
                    KEY_RETAG to choice.retag,
                    KEY_REDOWNLOAD to choice.redownload,
                    KEY_DRY_RUN to choice.dryRun,
                )
            val request = OneTimeWorkRequestBuilder<DownloadTagRepairWorker>().setInputData(input).build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }

        private fun progressData(progress: RepairProgress): Data =
            workDataOf(KEY_TIER to progress.tier.name, KEY_DONE to progress.done, KEY_TOTAL to progress.total)

        internal fun outputData(outcome: RepairOutcome): Data =
            workDataOf(
                KEY_ADOPTED to outcome.adopted,
                KEY_JOINED to outcome.joined,
                KEY_ANSWERED to outcome.answered,
                KEY_UNANSWERED to outcome.unanswered,
                KEY_REQUESTS to outcome.requests,
                KEY_TAGGED to outcome.retag.tagged,
                KEY_UNCHANGED to outcome.retag.unchanged,
                KEY_UNSUPPORTED to outcome.retag.unsupported,
                KEY_FAILED to outcome.retag.failed,
                KEY_QUEUED to outcome.queued,
                KEY_DRY_RUN to outcome.dryRun,
                KEY_FILES to fileLines(outcome.retag.files),
            )

        /** "OUTCOME|name" for each file, failures first, at most [MAX_FILE_LINES]. */
        internal fun fileLines(files: List<RepairFileResult>): Array<String> =
            files
                .sortedBy { if (it.outcome == TagWriteOutcome.FAILED) 0 else 1 }
                .take(MAX_FILE_LINES)
                .map { "${it.outcome.name}|${it.name.take(MAX_NAME_LENGTH)}" }
                .toTypedArray()

        /** [fileLines] read back. */
        fun filesOf(data: Data): List<RepairFileResult> =
            data.getStringArray(KEY_FILES).orEmpty().mapNotNull { line ->
                val outcome = runCatching { TagWriteOutcome.valueOf(line.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
                RepairFileResult(line.substringAfter('|'), outcome)
            }
    }
}

private const val TAG = "DownloadTagRepairWorker"

/** What the notification says while each tier runs. */
private val RepairTier.notificationText: Int
    get() =
        when (this) {
            RepairTier.ADOPT -> R.string.local_repair_tier_adopt_running
            RepairTier.LOOKUP -> R.string.local_repair_tier_lookup_running
            RepairTier.RETAG -> R.string.local_repair_tier_retag_running
            RepairTier.REDOWNLOAD -> R.string.local_repair_tier_redownload_running
        }
