package dev.vesper.app.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dev.vesper.app.data.SettingsRepository
import dev.vesper.app.receiver.AutoOffReceiver
import dev.vesper.app.receiver.ScheduleOffReceiver
import dev.vesper.app.receiver.ScheduleOnReceiver
import kotlinx.coroutines.flow.first
import java.util.Calendar

/**
 * All wall-clock scheduling (v0.2.0): the sleep timer and the daily night
 * window. Alarms are inexact (`setAndAllowWhileIdle`) — a couple of minutes
 * of drift is fine for night dimming and keeps the app free of the
 * SCHEDULE_EXACT_ALARM special access on Android 12+.
 */
object VesperAlarms {

    private const val REQ_AUTO_OFF = 2001
    private const val REQ_SCHEDULE_ON = 2002
    private const val REQ_SCHEDULE_OFF = 2003

    private fun alarmManager(context: Context): AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun pending(context: Context, cls: Class<*>, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, cls),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Next wall-clock occurrence of a minute-of-day, tomorrow if already past. */
    private fun nextOccurrence(from: Calendar, minutesOfDay: Int): Long {
        val target = from.clone() as Calendar
        target.set(Calendar.HOUR_OF_DAY, minutesOfDay / 60)
        target.set(Calendar.MINUTE, minutesOfDay % 60)
        target.set(Calendar.SECOND, 0)
        target.set(Calendar.MILLISECOND, 0)
        if (target.timeInMillis <= from.timeInMillis) target.add(Calendar.DAY_OF_YEAR, 1)
        return target.timeInMillis
    }

    /** Arm the auto-off alarm if a sleep timer is still pending; cancel otherwise. */
    suspend fun scheduleAutoOff(context: Context) {
        val app = context.applicationContext
        val end = SettingsRepository.flow(app).first().timerEnd
        val pi = pending(app, AutoOffReceiver::class.java, REQ_AUTO_OFF)
        val am = alarmManager(app)
        am.cancel(pi)
        if (end > System.currentTimeMillis()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
        }
    }

    /** Arm the two daily alarms of the night window (start / stop). */
    suspend fun scheduleDaily(context: Context) {
        val app = context.applicationContext
        val state = SettingsRepository.flow(app).first()
        val am = alarmManager(app)
        val onPi = pending(app, ScheduleOnReceiver::class.java, REQ_SCHEDULE_ON)
        val offPi = pending(app, ScheduleOffReceiver::class.java, REQ_SCHEDULE_OFF)
        am.cancel(onPi)
        am.cancel(offPi)
        if (!state.scheduleEnabled) return
        val now = Calendar.getInstance()
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextOccurrence(now, state.sleepStartMin), onPi)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextOccurrence(now, state.sleepEndMin), offPi)
    }

    /** Re-arm everything (after reboot or any schedule change). */
    suspend fun rearmAll(context: Context) {
        scheduleAutoOff(context)
        scheduleDaily(context)
    }
}
