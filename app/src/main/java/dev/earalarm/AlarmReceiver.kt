package dev.earalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 毎日繰り返し: 鳴った時点で翌日分を予約
        if (intent.action == Scheduler.ACTION_FIRE) Scheduler.apply(context)
        context.startForegroundService(Intent(context, AlarmService::class.java))
    }
}
