package dev.vesper.app.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.core.content.ContextCompat
import dev.vesper.app.data.DEFAULT_PRESETS
import dev.vesper.app.data.DimState
import dev.vesper.app.data.PRESET_CUSTOM
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.data.TintPreset
import dev.vesper.app.data.VesperPreset
import dev.vesper.app.scheduler.VesperAlarms
import dev.vesper.app.service.DimService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Unidirectional flow (architecture doc, section 4.3): the UI writes keys
 * to DataStore and reads the same state back; the service reacts to the
 * same stream. The screen never talks to WindowManager directly.
 */
class VesperViewModel(app: Application) : AndroidViewModel(app) {

    val state = SettingsRepository.flow(app)
        .stateIn(viewModelScope, SharingStarted.Eagerly, DimState())

    val presets: List<VesperPreset> = DEFAULT_PRESETS

    fun toggle() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val newEnabled = !state.value.enabled
            // Persist first, then start the service: its first collected
            // emission already sees the new state.
            SettingsRepository.setEnabled(app, newEnabled)
            if (newEnabled) {
                try {
                    ContextCompat.startForegroundService(app, DimService.startIntent(app))
                } catch (e: Exception) {
                    SettingsRepository.setEnabled(app, false)
                }
            }
        }
    }

    fun setIntensity(value: Int) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setIntensity(app, value)
            SettingsRepository.setActivePreset(app, PRESET_CUSTOM)
        }
    }

    fun setTint(tint: TintPreset) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setTint(app, tint)
            SettingsRepository.setActivePreset(app, PRESET_CUSTOM)
        }
    }

    fun applyPreset(preset: VesperPreset) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.applyPreset(app, preset)
            if (!state.value.enabled) {
                SettingsRepository.setEnabled(app, true)
                try {
                    ContextCompat.startForegroundService(app, DimService.startIntent(app))
                } catch (e: Exception) {
                    SettingsRepository.setEnabled(app, false)
                }
            }
        }
    }

    fun setTransition(seconds: Int) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setTransitionSeconds(app, seconds)
        }
    }

    // ------------------------------------------------ sleep timer / schedule

    fun startSleepTimer(minutes: Int) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setTimerEnd(app, System.currentTimeMillis() + minutes * 60_000L)
            VesperAlarms.scheduleAutoOff(app)
        }
    }

    fun cancelSleepTimer() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setTimerEnd(app, 0L)
            VesperAlarms.scheduleAutoOff(app) // alarm gets cancelled
        }
    }

    fun setScheduleEnabled(value: Boolean) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setScheduleEnabled(app, value)
            VesperAlarms.scheduleDaily(app)
        }
    }

    fun setSleepTime(startMinutes: Int, endMinutes: Int) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            SettingsRepository.setSleepStart(app, startMinutes)
            SettingsRepository.setSleepEnd(app, endMinutes)
            VesperAlarms.scheduleDaily(app)
        }
    }
}
