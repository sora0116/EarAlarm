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
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var volumeLabel: TextView
    private lateinit var sound: TextView
    private lateinit var soundReset: Button

    companion object {
        private const val REQUEST_SOUND = 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        list = findViewById(R.id.alarms)
        status = findViewById(R.id.status)
        volumeLabel = findViewById(R.id.volumeLabel)
        val volume = findViewById<SeekBar>(R.id.volume)
        val fallback = findViewById<Switch>(R.id.fallback)

        findViewById<Button>(R.id.add).setOnClickListener {
            pickTime(7, 0) { h, m -> save(Alarm(prefs.newId(), h, m, true)) }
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

        sound = findViewById(R.id.sound)
        soundReset = findViewById(R.id.soundReset)
        sound.setOnClickListener {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("audio/*"),
                REQUEST_SOUND
            )
        }
        soundReset.setOnClickListener { setSound(null) }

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
        Scheduler.applyAll(this)
        render()
    }

    private fun pickTime(hour: Int, minute: Int, onSet: (Int, Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> onSet(h, m) }, hour, minute, DateFormat.is24HourFormat(this))
            .show()
    }

    private fun save(alarm: Alarm) {
        Scheduler.cancel(this, alarm.id)
        prefs.upsert(alarm)
        Scheduler.apply(this, alarm)
        render()
    }

    private fun delete(alarm: Alarm) {
        Scheduler.cancel(this, alarm.id)
        prefs.remove(alarm.id)
        render()
    }

    private fun renderAlarms(alarms: List<Alarm>) {
        list.removeAllViews()
        for (alarm in alarms) {
            val row = layoutInflater.inflate(R.layout.item_alarm, list, false)
            val time = row.findViewById<TextView>(R.id.time)
            val enabled = row.findViewById<Switch>(R.id.enabled)
            time.text = String.format(Locale.ROOT, "%02d:%02d", alarm.hour, alarm.minute)
            time.alpha = if (alarm.enabled) 1f else 0.4f
            time.setOnClickListener {
                pickTime(alarm.hour, alarm.minute) { h, m ->
                    save(alarm.copy(hour = h, minute = m, enabled = true))
                }
            }
            enabled.isChecked = alarm.enabled
            enabled.setOnCheckedChangeListener { _, on -> save(alarm.copy(enabled = on)) }
            row.findViewById<Button>(R.id.delete).setOnClickListener { delete(alarm) }
            list.addView(row)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SOUND || resultCode != RESULT_OK) return
        setSound(data?.data)
    }

    /** 音声ファイルを保存 (null で端末のアラーム音に戻す)。再起動後も読めるよう権限を永続化する */
    private fun setSound(uri: Uri?) {
        prefs.soundUri?.let { old ->
            try {
                contentResolver.releasePersistableUriPermission(
                    Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
        }
        if (uri == null) {
            prefs.soundUri = null
            prefs.soundName = null
        } else {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
            }
            prefs.soundUri = uri.toString()
            prefs.soundName = displayName(uri)
        }
        render()
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment ?: "音声ファイル"

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        render()
    }

    private fun render() {
        val alarms = prefs.alarms
        renderAlarms(alarms)
        renderVolume()
        sound.text = "アラーム音  ${prefs.soundName ?: "端末のアラーム音"}"
        soundReset.visibility = if (prefs.soundUri != null) View.VISIBLE else View.GONE

        status.text = when (missingPermission()) {
            Missing.NOTIFICATION -> "通知が許可されていません（タップで設定）"
            Missing.FULL_SCREEN -> "全画面通知が許可されていません（タップで設定）"
            Missing.EXACT_ALARM -> "アラームの許可がありません（タップで設定）"
            null -> Scheduler.nextOf(alarms)?.let { at ->
                val mins = (at - System.currentTimeMillis()) / 60_000 + 1
                "次回 ${DateFormat.format("M/d (E) HH:mm", Date(at))}  あと${mins / 60}時間${mins % 60}分"
            } ?: "オフ"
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
