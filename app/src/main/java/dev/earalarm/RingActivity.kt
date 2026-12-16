package dev.earalarm

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.widget.Button

class RingActivity : Activity() {

    private val doneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContentView(R.layout.activity_ring)

        findViewById<Button>(R.id.stop).setOnClickListener { send(AlarmService.ACTION_STOP) }
        findViewById<Button>(R.id.snooze).setOnClickListener { send(AlarmService.ACTION_SNOOZE) }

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
