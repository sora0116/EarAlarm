package dev.earalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(Scheduler.EXTRA_ID, -1)
        val prefs = Prefs(context)
        when (intent.action) {
            Scheduler.ACTION_FIRE -> {
                // 削除・オフ済みのアラームなら鳴らさない
                val alarm = prefs.alarm(id)?.takeIf { it.enabled } ?: return
                // 毎日繰り返し: 鳴った時点で翌日分を予約
                Scheduler.apply(context, alarm)
            }
            Scheduler.ACTION_SNOOZE_FIRE -> {
                if (prefs.snoozeId == id) prefs.snoozeId = -1
            }
            else -> return
        }
        context.startForegroundService(
            Intent(context, AlarmService::class.java).putExtra(Scheduler.EXTRA_ID, id)
        )
    }
}
