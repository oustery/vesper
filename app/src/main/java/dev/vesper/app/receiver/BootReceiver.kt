package dev.vesper.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.scheduler.VesperAlarms
import dev.vesper.app.service.startDimService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Alarms and the sticky service do not survive a reboot, so the overlay
 * state is restored and the sleep timer / night window are re-armed here.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val state = runBlocking { SettingsRepository.flow(context).first() }
        // Sleep timer and night window alarms.
        try {
            runBlocking { VesperAlarms.rearmAll(context) }
        } catch (e: Exception) {
            // Alarm scheduling failed; the user can re-arm from the app.
        }
        if (!state.enabled || !Settings.canDrawOverlays(context)) return
        try {
            startDimService(context)
        } catch (e: Exception) {
            // Some firmwares restrict FGS starts after boot; the user can
            // re-enable from the app — state stays consistent.
        }
    }
}
