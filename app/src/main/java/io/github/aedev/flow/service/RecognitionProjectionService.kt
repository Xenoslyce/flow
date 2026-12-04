package io.github.aedev.flow.service

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.aedev.flow.R
import io.github.aedev.flow.data.recognition.MusicRecognitionRepository
import io.github.aedev.flow.data.recognition.audio.RecognitionAudioSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Runs one phone-audio recognition. Android only hands out a MediaProjection to a service that is
 * already in the foreground with the mediaProjection type, so the screen passes the consent result here.
 */
@AndroidEntryPoint
class RecognitionProjectionService : Service() {
    @Inject lateinit var repository: MusicRecognitionRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // Promote first: a service started with startForegroundService must call startForeground.
        val promoted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching { promote() }.isSuccess
        if (job?.isActive == true) return START_NOT_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        val projection =
            if (promoted && resultCode == Activity.RESULT_OK && data != null) {
                runCatching {
                    getSystemService(MediaProjectionManager::class.java)?.getMediaProjection(resultCode, data)
                }.getOrNull()
            } else {
                null
            }
        if (projection == null) {
            finish()
            return START_NOT_STICKY
        }
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    job?.cancel()
                }
            },
            Handler(Looper.getMainLooper()),
        )
        job =
            scope.launch {
                try {
                    repository.recognize(RecognitionAudioSource.DeviceAudio(projection))
                } finally {
                    finish()
                }
            }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun promote() {
        ensureChannel(this)
        val notification =
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.recognition_projection_notification))
                .setSmallIcon(R.drawable.ic_notification_logo)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        ServiceCompat.startForeground(this, NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "flow_song_recognition"
        private const val NOTIF_ID = 4097
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"

        /** Starts a recognition from the screen-capture consent result. */
        fun start(
            context: Context,
            resultCode: Int,
            data: Intent,
        ) {
            val intent =
                Intent(context, RecognitionProjectionService::class.java)
                    .putExtra(EXTRA_RESULT_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.recognition_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }
}
