package dev.earalarm

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var time: TextView
    private lateinit var status: TextView
    private lateinit var volumeLabel: TextView
    private lateinit var enabled: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        time = findViewById(R.id.time)
        status = findViewById(R.id.status)
        volumeLabel = findViewById(R.id.volumeLabel)
        enabled = findViewById(R.id.enabled)
        val volume = findViewById<SeekBar>(R.id.volume)
        val fallback = findViewById<Switch>(R.id.fallback)

        time.setOnClickListener {
            TimePickerDialog(this, { _, h, m ->
                prefs.hour = h
                prefs.minute = m
                prefs.enabled = true
                Scheduler.cancelSnooze(this)
                Scheduler.apply(this)
                render()
            }, prefs.hour, prefs.minute, DateFormat.is24HourFormat(this)).show()
        }

        enabled.setOnCheckedChangeListener { _, on ->
            if (prefs.enabled == on) return@setOnCheckedChangeListener
            prefs.enabled = on
            Scheduler.apply(this)
            render()
        }

        volume.progress = prefs.volume
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) {
                prefs.volume = v
                renderVolume()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })

        fallback.isChecked = prefs.speakerFallback
        fallback.setOnCheckedChangeListener { _, on -> prefs.speakerFallback = on }

        findViewById<Button>(R.id.test).setOnClickListener {
            startForegroundService(Intent(this, AlarmService::class.java))
            startActivity(Intent(this, RingActivity::class.java))
        }

        status.setOnClickListener { fixPermission() }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    override fun onResume() {
        super.onResume()
        Scheduler.apply(this)
        render()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        render()
    }

    private fun render() {
        time.text = String.format(Locale.ROOT, "%02d:%02d", prefs.hour, prefs.minute)
        enabled.isChecked = prefs.enabled
        time.alpha = if (prefs.enabled) 1f else 0.4f
        renderVolume()

        status.text = when (missingPermission()) {
            Missing.NOTIFICATION -> "通知が許可されていません（タップで設定）"
            Missing.FULL_SCREEN -> "全画面通知が許可されていません（タップで設定）"
            Missing.EXACT_ALARM -> "アラームの許可がありません（タップで設定）"
            null -> if (prefs.enabled) {
                val at = Scheduler.nextTrigger(prefs.hour, prefs.minute)
                val mins = (at - System.currentTimeMillis()) / 60_000 + 1
                "${DateFormat.format("M/d (E)", Date(at))}  あと${mins / 60}時間${mins % 60}分"
            } else "オフ"
        }
    }

    private fun renderVolume() {
        volumeLabel.text = "アラーム中の音量  ${prefs.volume}%"
    }

    private enum class Missing { NOTIFICATION, FULL_SCREEN, EXACT_ALARM }

    private fun missingPermission(): Missing? {
        val nm = getSystemService(NotificationManager::class.java)
        return when {
            !nm.areNotificationsEnabled() -> Missing.NOTIFICATION
            Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent() -> Missing.FULL_SCREEN
            !Scheduler.canSchedule(this) -> Missing.EXACT_ALARM
            else -> null
        }
    }

    private fun fixPermission() {
        val pkg = Uri.parse("package:$packageName")
        val intent = when (missingPermission()) {
            Missing.NOTIFICATION -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            Missing.FULL_SCREEN -> if (Build.VERSION.SDK_INT >= 34)
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg) else return
            Missing.EXACT_ALARM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else return
            null -> return
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        }
    }
}
