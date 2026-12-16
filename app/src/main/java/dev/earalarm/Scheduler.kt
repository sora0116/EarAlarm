package dev.earalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object Scheduler {
    const val ACTION_FIRE = "dev.earalarm.FIRE"
    const val ACTION_SNOOZE_FIRE = "dev.earalarm.SNOOZE_FIRE"
    private const val CODE_MAIN = 0
    private const val CODE_SNOOZE = 1
    const val SNOOZE_MINUTES = 5

    fun nextTrigger(hour: Int, minute: Int): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun canSchedule(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager(context).canScheduleExactAlarms()

    /** 設定内容に合わせて次回アラームを予約 / 解除する */
    fun apply(context: Context) {
        val p = Prefs(context)
        if (p.enabled) {
            set(context, nextTrigger(p.hour, p.minute), ACTION_FIRE, CODE_MAIN)
        } else {
            alarmManager(context).cancel(broadcast(context, ACTION_FIRE, CODE_MAIN))
            cancelSnooze(context)
        }
    }

    fun snooze(context: Context) {
        set(context, System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L, ACTION_SNOOZE_FIRE, CODE_SNOOZE)
    }

    fun cancelSnooze(context: Context) {
        alarmManager(context).cancel(broadcast(context, ACTION_SNOOZE_FIRE, CODE_SNOOZE))
    }

    private fun set(context: Context, at: Long, action: String, code: Int) {
        if (!canSchedule(context)) return
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager(context).setAlarmClock(
                AlarmManager.AlarmClockInfo(at, show),
                broadcast(context, action, code)
            )
        } catch (_: SecurityException) {
        }
    }

    private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun alarmManager(context: Context) =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
}
