package dev.vesper.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.vesper.app.data.TintPreset
import dev.vesper.app.data.presetName
import dev.vesper.app.vm.VesperViewModel
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VesperTheme {
                VesperApp()
            }
        }
    }
}

@Composable
fun VesperApp() {
    val context = LocalContext.current
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    // Re-check on every resume: the user may come back from the system
    // screen having just granted the overlay permission.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (overlayGranted) HomeScreen() else PermissionScreen()
}

// ------------------------------------------------------------- onboarding

@Composable
fun PermissionScreen() {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.Nightlight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text(
            "Ночь под рукой",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Vesper затемняет экран поверх любых приложений. Для этого нужно " +
                "разрешение «Поверх других приложений» — оно используется только " +
                "для полупрозрачного затемняющего слоя.\n\n" +
                "Безопасность: интенсивность ограничена 90 %, а выключатель всегда " +
                "в уведомлении и плитке шторки — экран не станет полностью чёрным.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        FilledTonalButton(
            onClick = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                context.startActivity(intent)
            },
        ) {
            Text("Открыть настройки")
        }
    }
}

// ------------------------------------------------------------------- home

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: VesperViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current

    // Ask once for notifications on API 33+: the ongoing notification is
    // the emergency switch (spec 7.4).
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Local slider value for smooth dragging; committed through DataStore,
    // so the overlay reacts live while the slider moves.
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    val sliderValue = if (dragging.isNaN()) state.intensity.toFloat() else dragging

    // Which schedule time is being edited: 0 = sleep start, 1 = wake end.
    var editingTime by remember { mutableStateOf<Int?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            LargeFloatingActionButton(
                onClick = { vm.toggle() },
                shape = if (state.enabled) RoundedCornerShape(30) else CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
            ) {
                Icon(
                    Icons.Filled.PowerSettingsNew,
                    contentDescription = if (state.enabled) "Выключить" else "Включить",
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 22.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            Text(
                if (state.enabled)
                    "${presetName(state.activePreset)} · ${state.intensity} %"
                else "Выключено · целевая ${state.intensity} %",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )

            // Intensity slider (F-01), hard limit 90 %.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Nightlight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Slider(
                    value = sliderValue,
                    onValueChange = {
                        dragging = it
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.setIntensity(it.toInt())
                    },
                    onValueChangeFinished = { dragging = Float.NaN },
                    valueRange = 0f..90f,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                )
                Text(
                    String.format(Locale.US, "%d %%", state.intensity),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            Text(
                "Максимум 90 % — экран никогда не станет полностью чёрным, " +
                    "выключатель всегда под рукой.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Scenario presets (F-05).
            Text("Пресеты", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.presets.take(2).forEach { preset ->
                    FilterChip(
                        selected = state.activePreset == preset.id,
                        onClick = { vm.applyPreset(preset) },
                        label = { Text(preset.name) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.presets.drop(2).forEach { preset ->
                    FilterChip(
                        selected = state.activePreset == preset.id,
                        onClick = { vm.applyPreset(preset) },
                        label = { Text(preset.name) },
                    )
                }
            }

            // Tint (F-02): amber / night red / neutral.
            Text("Цветовой тинт", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TintPreset.entries.forEach { tint ->
                    val selected = state.tintPreset == tint
                    val circle = Color(tint.argb)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(circle)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected)
                                    MaterialTheme.colorScheme.onBackground
                                else MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            )
                            .clickable { vm.setTint(tint) },
                    )
                }
            }
            Text(
                when (state.tintPreset) {
                    TintPreset.AMBER -> "Янтарный — мягкий тёплый, как лампа накаливания"
                    TintPreset.NIGHT_RED -> "Красный ночной — минимум синей составляющей"
                    TintPreset.NEUTRAL -> "Нейтральный — только затемнение, без окраски"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Sleep timer (v0.2.0): auto-off after a fixed interval.
            Text("Таймер засыпания", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 45, 60).forEach { minutes ->
                    AssistChip(
                        onClick = { vm.startSleepTimer(minutes) },
                        label = { Text("$minutes мин") },
                    )
                }
            }
            if (state.timerEnd > System.currentTimeMillis()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Выключение в ${formatClock(state.timerEnd)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AssistChip(onClick = { vm.cancelSleepTimer() }, label = { Text("Отменить") })
                }
            }

            // Night window schedule (v0.2.0): daily on/off by wall clock.
            Text("Расписание", style = MaterialTheme.typography.titleMedium)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Включать ночью по времени",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.scheduleEnabled,
                            onCheckedChange = { vm.setScheduleEnabled(it) },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Сон",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            minutesLabel(state.sleepStartMin),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { editingTime = 0 },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Подъём",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            minutesLabel(state.sleepEndMin),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { editingTime = 1 },
                        )
                    }
                }
            }

            // Fade duration (v0.2.0).
            Text("Длительность перехода", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3).forEach { seconds ->
                    FilterChip(
                        selected = state.transitionSeconds == seconds,
                        onClick = { vm.setTransition(seconds) },
                        label = { Text("$seconds с") },
                    )
                }
            }

            // Safety reminder (spec 7.4).
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Если экран почти чёрный", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Откройте шторку: уведомление Vesper содержит кнопку «Выкл», " +
                            "а плитка в быстрых настройках переключает затемнение одним " +
                            "касанием. Шторка и системные диалоги не затемняются.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(80.dp))
        }
    }

    // Time picker dialog for the night window.
    editingTime?.let { which ->
        val current = if (which == 0) state.sleepStartMin else state.sleepEndMin
        val pickerState = rememberTimePickerState(
            initialHour = current / 60,
            initialMinute = current % 60,
            is24Hour = true,
        )
        Dialog(onDismissRequest = { editingTime = null }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        if (which == 0) "Время сна" else "Время подъёма",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    TimePicker(state = pickerState)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { editingTime = null }) {
                            Text("Отмена")
                        }
                        TextButton(onClick = {
                            val picked = pickerState.hour * 60 + pickerState.minute
                            if (which == 0) vm.setSleepTime(picked, state.sleepEndMin)
                            else vm.setSleepTime(state.sleepStartMin, picked)
                            editingTime = null
                        }) {
                            Text("Готово")
                        }
                    }
                }
            }
        }
    }
}

private fun formatClock(epochMs: Long): String {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = epochMs
    return String.format(
        Locale.US,
        "%02d:%02d",
        cal.get(java.util.Calendar.HOUR_OF_DAY),
        cal.get(java.util.Calendar.MINUTE),
    )
}

private fun minutesLabel(minutes: Int): String =
    String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)
