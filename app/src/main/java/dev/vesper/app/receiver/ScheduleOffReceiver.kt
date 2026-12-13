package dev.vesper.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.scheduler.VesperAlarms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Night window closes: dim off (the running service observes the store), re-arm for tomorrow. */
class ScheduleOffReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext
                SettingsRepository.setEnabled(app, false)
                SettingsRepository.setTimerEnd(app, 0L)
                VesperAlarms.scheduleDaily(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
