package io.github.aedev.flow.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.aedev.flow.data.local.LocalDataManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Fork (Bandit's call, Dec 23): sets the bedtime alarm again after a reboot, which clears every alarm, and after the
 * clock or time zone changes, which moves when its local time falls. Reminders kept in WorkManager survive both, and
 * the app's start runs the rest of the profile's reconcile.
 */
class RescheduleRemindersReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action !in ACTIONS) return
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WellbeingAlarms.arm(app, LocalDataManager(app))
            } finally {
                result.finish()
            }
        }
    }

    private companion object {
        val ACTIONS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
            )
    }
}
