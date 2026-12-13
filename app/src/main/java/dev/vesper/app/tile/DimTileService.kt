package dev.vesper.app.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.data.presetName
import dev.vesper.app.service.DimService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * QS tile (spec F-03): a single tap toggles the last used preset,
 * the subtitle shows the current state. State is always read from
 * DataStore — the tile never keeps its own copy of the truth.
 */
class DimTileService : TileService() {

    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        val app = applicationContext
        val enabled = runBlocking { SettingsRepository.flow(app).first() }.enabled.not()
        // Write first, then start: the service's first flow emission already
        // sees the new state (no stale-state race).
        runBlocking { SettingsRepository.setEnabled(app, enabled) }
        if (enabled) {
            try {
                ContextCompat.startForegroundService(app, DimService.startIntent(app))
            } catch (e: Exception) {
                // FGS start restrictions on some OEM firmwares; state stays
                // correct, the user can start from the app.
            }
        }
        refresh()
    }

    private fun refresh() {
        val tile: Tile = qsTile ?: return
        val state = runBlocking { SettingsRepository.flow(applicationContext).first() }
        tile.state = if (state.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (state.enabled) {
            "${presetName(state.activePreset)} · ${state.intensity} %"
        } else {
            "Выключено"
        }
        tile.updateTile()
    }
}
