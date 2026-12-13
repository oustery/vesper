package dev.vesper.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.vesper.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Sleep timer expired: dim off, clear the timer key. */
class AutoOffReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext
                SettingsRepository.setTimerEnd(app, 0L)
                SettingsRepository.setEnabled(app, false)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
