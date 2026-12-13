package dev.vesper.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "vesper")

/** Color bases for the tint layer (applied with alpha = intensity/100). */
enum class TintPreset(val argb: Int) {
    AMBER(0xFFE9B368.toInt()),
    NIGHT_RED(0xFFB23A2E.toInt()),
    NEUTRAL(0xFF050505.toInt());

    companion object {
        fun from(id: String?): TintPreset = entries.firstOrNull { it.name == id } ?: AMBER
    }
}

/** Immutable snapshot of everything the overlay and the UI need. */
data class DimState(
    val enabled: Boolean = false,
    val intensity: Int = 40,
    val tintPreset: TintPreset = TintPreset.AMBER,
    val activePreset: String = PRESET_READING,
    val transitionSeconds: Int = 2,
) {
    /** Overlay layer color: tint base color with alpha scaled by intensity (max 90%). */
    val overlayColor: Int
        get() {
            val alpha = (intensity / 100f * 255f).toInt().coerceIn(0, 255)
            val base = tintPreset.argb
            return (alpha shl 24) or (base and 0x00FFFFFF)
        }
}

/** Scenario presets from the spec (section 3.1, F-05). */
data class VesperPreset(
    val id: String,
    val name: String,
    val intensity: Int,
    val tint: TintPreset,
)

const val PRESET_READING = "reading"
const val PRESET_NIGHT = "night"
const val PRESET_MOVIE = "movie"
const val PRESET_SLEEP = "sleep"
const val PRESET_CUSTOM = "custom"

val DEFAULT_PRESETS = listOf(
    VesperPreset(PRESET_READING, "Чтение", 40, TintPreset.AMBER),
    VesperPreset(PRESET_NIGHT, "Ночь", 70, TintPreset.NIGHT_RED),
    VesperPreset(PRESET_MOVIE, "Кино", 15, TintPreset.NEUTRAL),
    VesperPreset(PRESET_SLEEP, "Сон", 85, TintPreset.NIGHT_RED),
)

fun presetName(id: String): String =
    DEFAULT_PRESETS.firstOrNull { it.id == id }?.name
        ?: if (id == PRESET_CUSTOM) "Свой" else "Vesper"

/**
 * Single source of truth (architecture doc, section 4.3): UI, tile, receiver
 * and the service all read/write these keys; nobody touches the window
 * directly except [dev.vesper.app.service.DimService].
 */
object SettingsRepository {
    const val MAX_INTENSITY = 90 // never a fully black screen (safety, section 7.4)

    private val KEY_ENABLED = booleanPreferencesKey("overlay_enabled")
    private val KEY_INTENSITY = intPreferencesKey("intensity")
    private val KEY_TINT = stringPreferencesKey("tint_preset")
    private val KEY_ACTIVE = stringPreferencesKey("active_preset")
    private val KEY_TRANSITION = intPreferencesKey("transition_seconds")

    fun flow(context: Context): Flow<DimState> =
        context.applicationContext.dataStore.data.map { p ->
            DimState(
                enabled = p[KEY_ENABLED] ?: false,
                intensity = (p[KEY_INTENSITY] ?: 40).coerceIn(0, MAX_INTENSITY),
                tintPreset = TintPreset.from(p[KEY_TINT]),
                activePreset = p[KEY_ACTIVE] ?: PRESET_READING,
                transitionSeconds = (p[KEY_TRANSITION] ?: 2).coerceIn(1, 3),
            )
        }

    suspend fun setEnabled(context: Context, value: Boolean) {
        context.applicationContext.dataStore.edit { it[KEY_ENABLED] = value }
    }

    suspend fun setIntensity(context: Context, value: Int) {
        context.applicationContext.dataStore.edit {
            it[KEY_INTENSITY] = value.coerceIn(0, MAX_INTENSITY)
        }
    }

    suspend fun step(context: Context, delta: Int) {
        context.applicationContext.dataStore.edit {
            val cur = (it[KEY_INTENSITY] ?: 40).coerceIn(0, MAX_INTENSITY)
            it[KEY_INTENSITY] = (cur + delta).coerceIn(0, MAX_INTENSITY)
        }
    }

    suspend fun setTint(context: Context, tint: TintPreset) {
        context.applicationContext.dataStore.edit { it[KEY_TINT] = tint.name }
    }

    suspend fun setActivePreset(context: Context, id: String) {
        context.applicationContext.dataStore.edit { it[KEY_ACTIVE] = id }
    }

    suspend fun setTransitionSeconds(context: Context, seconds: Int) {
        context.applicationContext.dataStore.edit {
            it[KEY_TRANSITION] = seconds.coerceIn(1, 3)
        }
    }

    suspend fun applyPreset(context: Context, preset: VesperPreset) {
        context.applicationContext.dataStore.edit {
            it[KEY_INTENSITY] = preset.intensity.coerceIn(0, MAX_INTENSITY)
            it[KEY_TINT] = preset.tint.name
            it[KEY_ACTIVE] = preset.id
        }
    }
}
