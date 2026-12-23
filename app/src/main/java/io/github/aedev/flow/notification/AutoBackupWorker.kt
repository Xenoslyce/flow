package io.github.aedev.flow.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.R
import io.github.aedev.flow.data.backup.BackupKeyLostException
import io.github.aedev.flow.data.backup.BackupRuns
import io.github.aedev.flow.data.backup.SealedBackups
import io.github.aedev.flow.data.local.BackupRepository
import io.github.aedev.flow.data.local.LocalDataManager
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.profile.ActiveProfile
import io.github.aedev.flow.data.profile.ProfileSlices
import io.github.aedev.flow.utils.FlowCrashHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Days between automatic backups, or null when they are off. */
fun LocalDataManager.AutoBackupFrequency.periodDays(): Long? =
    when (this) {
        LocalDataManager.AutoBackupFrequency.NONE -> null
        LocalDataManager.AutoBackupFrequency.DAILY -> 1L
        LocalDataManager.AutoBackupFrequency.WEEKLY -> 7L
        LocalDataManager.AutoBackupFrequency.MONTHLY -> 30L
    }

/** What the worker needs from the app graph; it is created by WorkManager, not by Hilt. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AutoBackupEntryPoint {
    fun backupRepository(): BackupRepository

    fun profileSlices(): ProfileSlices

    fun sealedBackups(): SealedBackups
}

class AutoBackupWorker(
    private val appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    companion object {
        const val WORK_NAME = "auto_backup_work"
        const val NOTIFICATION_CHANNEL_ID = "auto_backup_channel"
        private const val NOTIFICATION_ID_SUCCESS = 5001
        private const val NOTIFICATION_ID_FAILURE = 5002

        fun scheduleBackup(
            context: Context,
            frequencyDays: Long,
        ) {
            WorkManager
                .getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.REPLACE, request(frequencyDays))
        }

        /**
         * A backup waits for an unmetered connection: the folder the user chose can be a cloud
         * provider reached through the document tree, and an unattended upload is not worth waking
         * the radio for. One to a local folder also waits, which is the cost of not knowing.
         */
        private fun request(frequencyDays: Long) =
            PeriodicWorkRequestBuilder<AutoBackupWorker>(frequencyDays, TimeUnit.DAYS)
                .setConstraints(
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                ).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
                .build()

        fun cancelBackup(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }

        /** A restored install brings the schedule back in settings but not in WorkManager, which isn't backed up. */
        suspend fun keepScheduled(context: Context) {
            val days = PlayerPreferences(context).autoBackupFrequency.first().periodDays() ?: return
            WorkManager
                .getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request(days))
        }

        /**
         * Puts WorkManager in line with the saved schedule now. A restore replaces the setting, and
         * [keepScheduled] only runs at startup, so the old schedule would otherwise run until then.
         */
        suspend fun applySchedule(context: Context) {
            val days = PlayerPreferences(context).autoBackupFrequency.first().periodDays()
            if (days == null) {
                cancelBackup(context)
            } else {
                WorkManager
                    .getInstance(context)
                    .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request(days))
            }
        }

        /** With two or more profiles only a master backup holds them all, so that is what the schedule writes. */
        fun effectiveType(
            chosen: LocalDataManager.AutoBackupType,
            profileCount: Int,
        ): LocalDataManager.AutoBackupType = if (profileCount >= 2) LocalDataManager.AutoBackupType.MASTER else chosen
    }

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val ldm = LocalDataManager(appContext)
            val playerPrefs = PlayerPreferences(appContext)

            val frequency = playerPrefs.autoBackupFrequency.first()
            if (frequency == LocalDataManager.AutoBackupFrequency.NONE) {
                return@withContext Result.success()
            }

            val folderUriStr =
                playerPrefs.autoBackupFolderUri.first()
                    // Fork: a schedule with no folder says so instead of failing without a word every period.
                    ?: return@withContext Result.failure().also {
                        showNotification(appContext, success = false, text = appContext.getString(R.string.auto_backup_no_folder))
                    }

            val folderUri = Uri.parse(folderUriStr)
            val profileCount =
                ActiveProfile
                    .registry(appContext)
                    .state
                    .first()
                    .profiles.size
            val type = effectiveType(playerPrefs.autoBackupType.first(), profileCount)
            val dependencies = EntryPointAccessors.fromApplication(appContext, AutoBackupEntryPoint::class.java)
            val backupRepo = dependencies.backupRepository()

            // Fork: a backup or restore already running from the app holds the same files; this run tries again later.
            if (!BackupRuns.lock.tryLock()) return@withContext Result.retry()
            FlowCrashHandler.recordPhase("backup", "auto $type start")
            // While Encrypt backups is on, the backup is a sealed full one whatever the type (Flow Ultra).
            val result =
                try {
                    dependencies.sealedBackups().exportToFolderIfOn(folderUri) ?: when (type) {
                        LocalDataManager.AutoBackupType.APP_DATA -> {
                            backupRepo.exportDataToFolder(folderUri)
                        }

                        LocalDataManager.AutoBackupType.BRAIN -> {
                            backupRepo.exportBrainToFolder(folderUri)
                        }

                        LocalDataManager.AutoBackupType.MASTER -> {
                            dependencies.profileSlices().exportMasterToFolder(folderUri)
                        }
                    }
                } finally {
                    BackupRuns.lock.unlock()
                }
            // Fork: a profile the file leaves out is named, never a plain success.
            val missing = (result.getOrNull() as? List<*>).orEmpty().filterIsInstance<String>()

            FlowCrashHandler.recordPhase("backup", "auto $type ${if (result.isSuccess) "done" else "failed"}")
            return@withContext if (result.isSuccess) {
                ldm.setAutoBackupLastRun(System.currentTimeMillis())
                val note =
                    missing.takeIf { it.isNotEmpty() }?.let {
                        appContext.getString(
                            R.string.master_backup_export_missing,
                            it.joinToString(),
                        )
                    }
                showNotification(appContext, success = true, text = note)
                Result.success()
            } else if (result.exceptionOrNull() is BackupKeyLostException) {
                // Retrying can't bring the key back, and nothing is written plain instead; the next period tries again.
                showNotification(appContext, success = false, text = appContext.getString(R.string.encrypt_backups_key_lost))
                Result.failure()
            } else {
                showNotification(appContext, success = false)
                Result.retry()
            }
        }

    private fun showNotification(
        context: Context,
        success: Boolean,
        text: String? = null,
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            val channel =
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    context.getString(R.string.auto_backup_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                )
            nm.createNotificationChannel(channel)
        }

        val titleRes = if (success) R.string.auto_backup_success else R.string.auto_backup_failed
        val notification =
            NotificationCompat
                .Builder(context, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_logo)
                .setContentTitle(context.getString(titleRes))
                .setContentText(text)
                .setStyle(text?.let { NotificationCompat.BigTextStyle().bigText(it) })
                .setAutoCancel(true)
                .build()

        val notifId = if (success) NOTIFICATION_ID_SUCCESS else NOTIFICATION_ID_FAILURE
        // Fork: the newest outcome is the only one showing, so a failure doesn't sit beside the later success.
        nm.cancel(if (success) NOTIFICATION_ID_FAILURE else NOTIFICATION_ID_SUCCESS)
        nm.notify(notifId, notification)
    }
}
