package dev.vesper.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.scheduler.VesperAlarms
import dev.vesper.app.service.startDimService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Night window opens. Apps holding SYSTEM_ALERT_WINDOW are exempt from the
 * Android 12+ background FGS-start restriction, so starting the service
 * from an alarm is allowed. Re-arms itself for the next day.
 */
class ScheduleOnReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext
                if (Settings.canDrawOverlays(app)) {
                    SettingsRepository.setEnabled(app, true)
                    try {
                        startDimService(app)
                    } catch (e: Exception) {
                        // Rare OEM restriction; state stays consistent.
                    }
                }
                VesperAlarms.scheduleDaily(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
