package dev.vesper.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.service.startDimService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Alarms and the sticky service do not survive a reboot, so the overlay
 * state is restored here (architecture doc, section 4.6).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val state = runBlocking { SettingsRepository.flow(context).first() }
        if (!state.enabled || !Settings.canDrawOverlays(context)) return
        try {
            startDimService(context)
        } catch (e: Exception) {
            // Some firmwares restrict FGS starts after boot; the user can
            // re-enable from the app — state stays consistent.
        }
    }
}
