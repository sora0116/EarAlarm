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
    const val EXTRA_ID = "dev.earalarm.ID"
    private const val CODE_LEGACY = 0
    private const val CODE_SNOOZE = 1
    private const val CODE_ALARM_BASE = 1000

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

    /** 有効なアラームの中で一番早い次回時刻 */
    fun nextOf(alarms: List<Alarm>): Long? =
        alarms.filter { it.enabled }.minOfOrNull { nextTrigger(it.hour, it.minute) }

    fun canSchedule(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager(context).canScheduleExactAlarms()

    /** すべてのアラームを設定どおりに予約し直す */
    fun applyAll(context: Context) {
        // 旧バージョン (1件のみ) の予約が残っていれば消す
        alarmManager(context).cancel(broadcast(context, ACTION_FIRE, CODE_LEGACY, -1))
        Prefs(context).alarms.forEach { apply(context, it) }
    }

    fun apply(context: Context, alarm: Alarm) {
        if (alarm.enabled) {
            set(context, nextTrigger(alarm.hour, alarm.minute), ACTION_FIRE, code(alarm.id), alarm.id)
        } else {
            cancel(context, alarm.id)
        }
    }

    /** 予約とスヌーズを取り消す (オフにした・削除した時) */
    fun cancel(context: Context, id: Int) {
        alarmManager(context).cancel(broadcast(context, ACTION_FIRE, code(id), id))
        cancelSnoozeOf(context, id)
    }

    fun snooze(context: Context, id: Int, minutes: Int) {
        if (minutes <= 0) return
        Prefs(context).snoozeId = id
        set(
            context, System.currentTimeMillis() + minutes * 60_000L,
            ACTION_SNOOZE_FIRE, CODE_SNOOZE, id
        )
    }

    fun cancelSnoozeOf(context: Context, id: Int) {
        val prefs = Prefs(context)
        if (prefs.snoozeId != id) return
        alarmManager(context).cancel(broadcast(context, ACTION_SNOOZE_FIRE, CODE_SNOOZE, id))
        prefs.snoozeId = -1
    }

    private fun code(id: Int) = CODE_ALARM_BASE + id

    private fun set(context: Context, at: Long, action: String, code: Int, id: Int) {
        if (!canSchedule(context)) return
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager(context).setAlarmClock(
                AlarmManager.AlarmClockInfo(at, show),
                broadcast(context, action, code, id)
            )
        } catch (_: SecurityException) {
        }
    }

    private fun broadcast(context: Context, action: String, code: Int, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun alarmManager(context: Context) =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
}
