package dev.earalarm

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var language: TextView

    /** 設定パネルを開いているアラームのID */
    private val expanded = mutableSetOf<Int>()

    /** 音声ファイル選択中のアラームID */
    private var pickingSoundFor = -1

    companion object {
        private const val REQUEST_SOUND = 1
        private const val STATE_EXPANDED = "expanded"
        private const val STATE_PICKING = "picking"
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        list = findViewById(R.id.alarms)
        status = findViewById(R.id.status)

        savedInstanceState?.let {
            it.getIntArray(STATE_EXPANDED)?.let { ids -> expanded.addAll(ids.toList()) }
            pickingSoundFor = it.getInt(STATE_PICKING, -1)
        }

        findViewById<Button>(R.id.add).setOnClickListener {
            pickTime(7, 0) { h, m -> save(Alarm(prefs.newId(), h, m, true)) }
        }
        status.setOnClickListener { fixPermission() }
        language = findViewById(R.id.language)
        language.setOnClickListener { chooseLanguage() }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putIntArray(STATE_EXPANDED, expanded.toIntArray())
        outState.putInt(STATE_PICKING, pickingSoundFor)
    }

    override fun onResume() {
        super.onResume()
        Scheduler.applyAll(this)
        render()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        render()
    }

    // ---- アラームの保存 ----

    private fun pickTime(hour: Int, minute: Int, onSet: (Int, Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> onSet(h, m) }, hour, minute, DateFormat.is24HourFormat(this))
            .show()
    }

    /** 予約し直す必要のある変更 (時刻・オンオフ) */
    private fun save(alarm: Alarm) {
        Scheduler.cancel(this, alarm.id)
        prefs.upsert(alarm)
        Scheduler.apply(this, alarm)
        render()
    }

    /** 鳴り方の設定だけの変更 (予約はそのまま) */
    private fun update(alarm: Alarm, rerender: Boolean = true) {
        prefs.upsert(alarm)
        if (rerender) render()
    }

    /** 画面を作った後に保存された変更も含む、最新のアラーム */
    private fun fresh(alarm: Alarm): Alarm = prefs.alarm(alarm.id) ?: alarm

    private fun delete(alarm: Alarm) {
        Scheduler.cancel(this, alarm.id)
        prefs.remove(alarm.id)
        expanded.remove(alarm.id)
        releaseSoundIfUnused(alarm.soundUri)
        render()
    }

    // ---- アラーム音 ----

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SOUND || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val alarm = prefs.alarm(pickingSoundFor) ?: return
        pickingSoundFor = -1
        try {
            // 再起動後も読めるよう権限を永続化する
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
        update(fresh(alarm).copy(soundUri = uri.toString(), soundName = displayName(uri)))
        releaseSoundIfUnused(alarm.soundUri)
    }

    private fun resetSound(alarm: Alarm) {
        update(fresh(alarm).copy(soundUri = null, soundName = null))
        releaseSoundIfUnused(alarm.soundUri)
    }

    /** どのアラームも使わなくなったファイルの読み取り権限を手放す */
    private fun releaseSoundIfUnused(uri: String?) {
        if (uri == null || prefs.alarms.any { it.soundUri == uri }) return
        try {
            contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment

    // ---- 言語 ----

    private fun languageName(tag: String): String = getString(
        when (tag) {
            "en" -> R.string.language_en
            "ja" -> R.string.language_ja
            else -> R.string.language_system
        }
    )

    private fun chooseLanguage() {
        val current = Lang.current(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.language)
            .setSingleChoiceItems(
                Lang.TAGS.map { languageName(it) }.toTypedArray(),
                Lang.TAGS.indexOf(current).coerceAtLeast(0)
            ) { dialog, which ->
                dialog.dismiss()
                val tag = Lang.TAGS[which]
                if (tag != current) Lang.set(this, tag)
            }
            .show()
    }

    // ---- 表示 ----

    private fun render() {
        val alarms = prefs.alarms
        renderAlarms(alarms)
        language.text = getString(R.string.language_label, languageName(Lang.current(this)))
        status.text = when (missingPermission()) {
            Missing.NOTIFICATION -> getString(R.string.perm_notification)
            Missing.FULL_SCREEN -> getString(R.string.perm_full_screen)
            Missing.EXACT_ALARM -> getString(R.string.perm_exact_alarm)
            null -> Scheduler.nextOf(alarms)?.let { at ->
                val mins = ((at - System.currentTimeMillis()) / 60_000 + 1).toInt()
                getString(R.string.next_alarm, formatDateTime(at), mins / 60, mins % 60)
            } ?: getString(R.string.off)
        }
    }

    /** 端末の言語と12/24時間表示に合わせた「月日 曜日 時刻」 */
    private fun formatDateTime(at: Long): String {
        val skeleton = "MMMdEEE" + if (DateFormat.is24HourFormat(this)) "Hm" else "hma"
        val locale = Lang.locale(this)
        val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
        return SimpleDateFormat(pattern, locale).format(Date(at))
    }

    private fun renderAlarms(alarms: List<Alarm>) {
        list.removeAllViews()
        for (alarm in alarms) list.addView(alarmRow(alarm))
    }

    private fun alarmRow(alarm: Alarm): View {
        val row = layoutInflater.inflate(R.layout.item_alarm, list, false)

        row.findViewById<TextView>(R.id.time).apply {
            text = String.format(Locale.ROOT, "%02d:%02d", alarm.hour, alarm.minute)
            alpha = if (alarm.enabled) 1f else 0.4f
            setOnClickListener {
                pickTime(alarm.hour, alarm.minute) { h, m ->
                    save(fresh(alarm).copy(hour = h, minute = m, enabled = true))
                }
            }
        }
        row.findViewById<Switch>(R.id.enabled).apply {
            isChecked = alarm.enabled
            setOnCheckedChangeListener { _, on -> save(fresh(alarm).copy(enabled = on)) }
        }

        val open = alarm.id in expanded
        row.findViewById<View>(R.id.settings).visibility = if (open) View.VISIBLE else View.GONE
        row.findViewById<Button>(R.id.expand).apply {
            text = if (open) "▴" else "▾"
            setOnClickListener {
                if (!expanded.remove(alarm.id)) expanded.add(alarm.id)
                render()
            }
        }
        if (open) bindSettings(row, alarm)
        return row
    }

    private fun bindSettings(row: View, alarm: Alarm) {
        // 音量: ドラッグ中は表示だけ更新し、指を離したら保存
        val volumeLabel = row.findViewById<TextView>(R.id.volumeLabel)
        volumeLabel.text = getString(R.string.volume_label, alarm.volume)
        row.findViewById<SeekBar>(R.id.volume).apply {
            progress = alarm.volume
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) {
                    volumeLabel.text = getString(R.string.volume_label, v)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    update(fresh(alarm).copy(volume = s.progress), rerender = false)
                }
            })
        }

        row.findViewById<Switch>(R.id.vibrate).apply {
            isChecked = alarm.vibrate
            setOnCheckedChangeListener { _, on -> update(fresh(alarm).copy(vibrate = on)) }
        }

        // スヌーズ: タップで オフ → 5分 → 10分 → 15分 → オフ と切り替え
        row.findViewById<TextView>(R.id.snooze).apply {
            text = getString(
                R.string.snooze_label,
                if (alarm.snoozeMinutes > 0) getString(R.string.minutes, alarm.snoozeMinutes)
                else getString(R.string.off)
            )
            setOnClickListener {
                val choices = Alarm.SNOOZE_CHOICES
                val next = choices[(choices.indexOf(alarm.snoozeMinutes) + 1) % choices.size]
                if (next == 0) Scheduler.cancelSnoozeOf(this@MainActivity, alarm.id)
                update(fresh(alarm).copy(snoozeMinutes = next))
            }
        }

        row.findViewById<TextView>(R.id.sound).apply {
            text = getString(
                R.string.sound_label,
                when {
                    alarm.soundUri == null -> getString(R.string.default_sound)
                    else -> alarm.soundName ?: getString(R.string.audio_file)
                }
            )
            setOnClickListener {
                pickingSoundFor = alarm.id
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("audio/*"),
                    REQUEST_SOUND
                )
            }
        }
        row.findViewById<Button>(R.id.soundReset).apply {
            visibility = if (alarm.soundUri != null) View.VISIBLE else View.GONE
            setOnClickListener { resetSound(alarm) }
        }

        row.findViewById<Switch>(R.id.fallback).apply {
            isChecked = alarm.speakerFallback
            setOnCheckedChangeListener { _, on -> update(fresh(alarm).copy(speakerFallback = on)) }
        }

        row.findViewById<Button>(R.id.test).setOnClickListener {
            startForegroundService(
                Intent(this, AlarmService::class.java).putExtra(Scheduler.EXTRA_ID, alarm.id)
            )
            startActivity(Intent(this, RingActivity::class.java).putExtra(Scheduler.EXTRA_ID, alarm.id))
        }
        row.findViewById<Button>(R.id.delete).setOnClickListener { delete(alarm) }
    }

    // ---- 権限 ----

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
