package dev.earalarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * アラーム鳴動サービス。
 * - 音はメディアストリーム (USAGE_MEDIA) で再生し、イヤホンを優先出力に指定する。
 *   アラームストリームと違い、メディアはイヤホン接続中スピーカーから鳴らない。
 * - 鳴動中だけメディア音量を設定値まで徐々に上げ、停止時に元の音量へ戻す。
 */
class AlarmService : Service() {

    companion object {
        const val ACTION_STOP = "dev.earalarm.STOP"
        const val ACTION_SNOOZE = "dev.earalarm.SNOOZE"
        const val ACTION_DONE = "dev.earalarm.RING_DONE"
        private const val CHANNEL = "ring"
        private const val NOTIFICATION_ID = 1
        private const val RAMP_STEPS = 15          // 1秒ごとに15段階で上げる
        private const val TIMEOUT_MS = 10 * 60_000L // 10分で自動停止

        @Volatile
        var isRinging = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private var alarm = Alarm(-1, 0, 0, true) // 鳴っているアラーム (設定を含む)
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var focus: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedVolume = -1
    private var rampStep = 0
    private var rampRunnable: Runnable? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = evaluate()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = evaluate()
    }

    // イヤホンが抜けた瞬間 (出力がスピーカーに切り替わる直前) に届く
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            stopAudio() // ここで音量を戻せばイヤホン側の音量が元に戻る
            if (alarm.speakerFallback) handler.postDelayed({ evaluate() }, 500)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                Scheduler.snooze(this, alarm.id, alarm.snoozeMinutes)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (!isRinging) {
            val id = intent?.getIntExtra(Scheduler.EXTRA_ID, -1) ?: -1
            alarm = Prefs(this).alarm(id) ?: Alarm(id, 0, 0, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        if (isRinging) return START_NOT_STICKY
        isRinging = true

        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EarAlarm:ring")
            .apply { acquire(TIMEOUT_MS + 5_000) }

        if (alarm.vibrate) startVibration()
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        // 登録直後に現在の接続デバイスで onAudioDevicesAdded が呼ばれ、evaluate() が走る
        audio.registerAudioDeviceCallback(deviceCallback, handler)
        handler.postDelayed({ stopSelf() }, TIMEOUT_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (isRinging) {
            audio.unregisterAudioDeviceCallback(deviceCallback)
            try { unregisterReceiver(noisyReceiver) } catch (_: IllegalArgumentException) {}
            stopAudio()
            vibrator?.cancel()
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        isRinging = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        sendBroadcast(Intent(ACTION_DONE).setPackage(packageName))
        super.onDestroy()
    }

    /** 現在の接続状態に応じて音を鳴らす / 止める / 出力先を切り替える */
    private fun evaluate() {
        if (!isRinging) return
        val headset = findHeadset()
        val wantAudio = headset != null || alarm.speakerFallback
        val p = player
        when {
            wantAudio && p == null -> startAudio(headset)
            !wantAudio && p != null -> stopAudio()
            p != null -> p.setPreferredDevice(headset)
        }
    }

    private fun findHeadset(): AudioDeviceInfo? {
        val priority = buildList {
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        }
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        for (type in priority) outputs.firstOrNull { it.type == type }?.let { return it }
        return null
    }

    private fun startAudio(device: AudioDeviceInfo?) {
        val mp = createPlayer() ?: return
        if (device != null) mp.setPreferredDevice(device)
        player = mp

        val attrs = mediaAttributes()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .build()
            .also { audio.requestAudioFocus(it) }

        // 元の音量を保存し、小さめの音から設定値まで徐々に上げる
        savedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = (maxVol * alarm.volume / 100f).roundToInt().coerceIn(1, maxVol)
        val start = max(1, target / 3)
        rampStep = 0
        setVolume(start)
        mp.start()

        rampRunnable = object : Runnable {
            override fun run() {
                rampStep++
                setVolume(start + (target - start) * rampStep / RAMP_STEPS)
                if (rampStep < RAMP_STEPS) handler.postDelayed(this, 1_000)
            }
        }.also { handler.postDelayed(it, 1_000) }
    }

    private fun stopAudio() {
        rampRunnable?.let { handler.removeCallbacks(it) }
        rampRunnable = null
        player?.let {
            try { it.stop() } catch (_: IllegalStateException) {}
            it.release()
        }
        player = null
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        if (savedVolume >= 0) setVolume(savedVolume)
        savedVolume = -1
    }

    private fun setVolume(v: Int) {
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
        } catch (_: SecurityException) {
        }
    }

    private fun mediaAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    /** 選んだ音声ファイル → 端末のアラーム音 → 内蔵ビープ音 の順に、再生できるものを使う */
    private fun createPlayer(): MediaPlayer? {
        val sources = listOf<(MediaPlayer) -> Unit>(
            { mp ->
                val uri = alarm.soundUri ?: error("no custom sound")
                mp.setDataSource(this, Uri.parse(uri))
            },
            { mp ->
                val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: error("no alarm uri")
                mp.setDataSource(this, uri)
            },
            { mp ->
                resources.openRawResourceFd(R.raw.beep).use { mp.setDataSource(it) }
            }
        )
        for (setSource in sources) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(mediaAttributes())
                mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                setSource(mp)
                mp.isLooping = true
                mp.prepare()
                return mp
            } catch (_: Exception) {
                mp.release()
            }
        }
        return null
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = v
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0), attrs)
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        // 毎回呼ぶことで、言語を切り替えたときにチャンネル名も更新される
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.alarm), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
            }
        )
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val ring = PendingIntent.getActivity(
            this, 0,
            Intent(this, RingActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(Scheduler.EXTRA_ID, alarm.id),
            flags
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AlarmService::class.java).setAction(ACTION_STOP), flags
        )
        val snooze = PendingIntent.getService(
            this, 2, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE), flags
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.alarm))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(ring)
            .setFullScreenIntent(ring, true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
        if (alarm.snoozeMinutes > 0) {
            builder.addAction(Notification.Action.Builder(null, getString(R.string.snooze), snooze).build())
        }
        return builder.build()
    }
}
