package dev.earalarm

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.View
import android.widget.Button

class RingActivity : Activity() {

    private val doneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContentView(R.layout.activity_ring)

        findViewById<Button>(R.id.stop).setOnClickListener { send(AlarmService.ACTION_STOP) }
        val minutes = Prefs(this).alarm(intent.getIntExtra(Scheduler.EXTRA_ID, -1))?.snoozeMinutes ?: 0
        findViewById<Button>(R.id.snooze).apply {
            if (minutes > 0) {
                text = getString(R.string.snooze_minutes, minutes)
                setOnClickListener { send(AlarmService.ACTION_SNOOZE) }
            } else {
                visibility = View.GONE
            }
        }

        // RECEIVER_NOT_EXPORTED は Android 13 未満では無視される (定数はコンパイル時に埋め込まれる)
        @SuppressLint("InlinedApi")
        registerReceiver(doneReceiver, IntentFilter(AlarmService.ACTION_DONE), RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() {
        unregisterReceiver(doneReceiver)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 戻るボタンでは止めない
    }

    private fun send(action: String) {
        startService(Intent(this, AlarmService::class.java).setAction(action))
        finish()
    }
}
