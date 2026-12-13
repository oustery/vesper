package dev.vesper.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.animation.ValueAnimator
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.vesper.app.R
import dev.vesper.app.data.DimState
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.data.presetName
import dev.vesper.app.scheduler.VesperAlarms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The only component that owns the system overlay window (architecture
 * doc, section 4.4). Touches pass through the layer: the window combines
 * FLAG_NOT_TOUCHABLE with FLAG_NOT_FOCUSABLE, so apps under it stay
 * fully interactive.
 */
class DimService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val windowManager: WindowManager
        get() = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: View? = null
    private var currentColor: Int = Color.TRANSPARENT
    private var animator: ValueAnimator? = null
    private var lastEnabled: Boolean? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        scope.launch {
            SettingsRepository.flow(applicationContext).collect { handleState(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val app = applicationContext
        when (intent?.action) {
            ACTION_STOP -> scope.launch { SettingsRepository.setEnabled(app, false) }
            ACTION_STEP_UP -> scope.launch { SettingsRepository.step(app, +5) }
            ACTION_STEP_DOWN -> scope.launch { SettingsRepository.step(app, -5) }
            ACTION_TIMER -> {
                val minutes = intent.getIntExtra(EXTRA_TIMER_MINUTES, TIMER_DEFAULT_MINUTES)
                    .coerceIn(1, 120)
                scope.launch {
                    SettingsRepository.setTimerEnd(app, System.currentTimeMillis() + minutes * 60_000L)
                    VesperAlarms.scheduleAutoOff(app)
                }
            }
        }
        // START_STICKY: after the system kills us we re-read the store and
        // restore the overlay exactly as it was.
        return START_STICKY
    }

    override fun onDestroy() {
        animator?.cancel()
        removeOverlay()
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- state

    private fun handleState(state: DimState) {
        val wasEnabled = lastEnabled
        lastEnabled = state.enabled
        updateNotification(state)

        if (state.enabled) {
            if (overlayView == null && Settings.canDrawOverlays(this)) addOverlay()
            if (overlayView != null) animateTo(state.overlayColor, state.transitionSeconds, onEnd = null)
        } else {
            if (overlayView == null && wasEnabled != true) {
                // Freshly started with overlay disabled: nothing to show.
                stopSafely()
                return
            }
            animateTo(Color.TRANSPARENT, state.transitionSeconds) { removeOverlay(); stopSafely() }
        }
    }

    private fun animateTo(target: Int, seconds: Int, onEnd: (() -> Unit)?) {
        animator?.cancel()
        animator = ValueAnimator.ofArgb(currentColor, target).apply {
            duration = seconds * 1000L
            addUpdateListener {
                currentColor = it.animatedValue as Int
                overlayView?.setBackgroundColor(currentColor)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    canceled = true
                }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    // onAnimationEnd also fires after cancel(); only a fully
                    // completed fade may detach the overlay / stop the service.
                    if (!canceled) onEnd?.invoke()
                }
            })
            start()
        }
    }

    // -------------------------------------------------------------- overlay

    private fun addOverlay() {
        val view = View(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        view.setBackgroundColor(Color.TRANSPARENT)
        try {
            windowManager.addView(view, params)
            overlayView = view
        } catch (e: Exception) {
            overlayView = null
        }
    }

    private fun removeOverlay() {
        try {
            overlayView?.let { windowManager.removeView(it) }
        } catch (e: Exception) {
            // view already detached
        }
        overlayView = null
        currentColor = Color.TRANSPARENT
    }

    // --------------------------------------------------------- notification

    private fun pending(action: String): PendingIntent =
        PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, DimService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** "45 мин" button: sets the sleep timer from the shade. */
    private fun pendingTimer(): PendingIntent =
        PendingIntent.getService(
            this,
            ACTION_TIMER.hashCode(),
            Intent(this, DimService::class.java)
                .setAction(ACTION_TIMER)
                .putExtra(EXTRA_TIMER_MINUTES, TIMER_DEFAULT_MINUTES),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun formatClock(epochMs: Long): String {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = epochMs
        return String.format(
            java.util.Locale.US,
            "%02d:%02d",
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
        )
    }

    private fun notificationText(state: DimState): String = when {
        !state.enabled -> "Выключено"
        state.timerEnd > System.currentTimeMillis() ->
            "${presetName(state.activePreset)} · ${state.intensity} % · таймер до ${formatClock(state.timerEnd)}"
        else -> "${presetName(state.activePreset)} · ${state.intensity} %"
    }

    private fun buildNotification(state: DimState): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle("Vesper")
            .setContentText(notificationText(state))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "−5 %", pending(ACTION_STEP_DOWN))
            .addAction(0, "+5 %", pending(ACTION_STEP_UP))
            .addAction(0, "45 мин", pendingTimer())
            .addAction(0, "Выкл", pending(ACTION_STOP))
            .build()

    private fun updateNotification(state: DimState) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun startForegroundCompat() {
        val notification = buildNotification(
            DimState(enabled = false) // placeholder; replaced by the first state emission
        )
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Затемнение экрана",
            NotificationManager.IMPORTANCE_LOW, // silent at night
        ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun stopSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val CHANNEL_ID = "vesper_dim"
        const val NOTIFICATION_ID = 1
        const val ACTION_START = "dev.vesper.app.action.START"
        const val ACTION_STOP = "dev.vesper.app.action.STOP"
        const val ACTION_STEP_UP = "dev.vesper.app.action.STEP_UP"
        const val ACTION_STEP_DOWN = "dev.vesper.app.action.STEP_DOWN"
        const val ACTION_TIMER = "dev.vesper.app.action.TIMER"
        const val EXTRA_TIMER_MINUTES = "timer_minutes"
        const val TIMER_DEFAULT_MINUTES = 45

        fun startIntent(context: Context): Intent =
            Intent(context, DimService::class.java).setAction(ACTION_START)

        fun stopIntent(context: Context): Intent =
            Intent(context, DimService::class.java).setAction(ACTION_STOP)
    }
}

/** Convenience for receivers/UI: force the service to start. */
fun startDimService(context: Context) {
    ContextCompat.startForegroundService(context, DimService.startIntent(context))
}
