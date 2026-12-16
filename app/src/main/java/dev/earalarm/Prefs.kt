package dev.earalarm

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("alarm", Context.MODE_PRIVATE)

    var hour: Int
        get() = sp.getInt("hour", 7)
        set(v) = sp.edit().putInt("hour", v).apply()

    var minute: Int
        get() = sp.getInt("minute", 0)
        set(v) = sp.edit().putInt("minute", v).apply()

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** アラーム中のメディア音量 (最大値に対する%) */
    var volume: Int
        get() = sp.getInt("volume", 60)
        set(v) = sp.edit().putInt("volume", v).apply()

    /** アラーム音に使う音声ファイル (null なら端末のアラーム音) */
    var soundUri: String?
        get() = sp.getString("soundUri", null)
        set(v) = sp.edit().putString("soundUri", v).apply()

    var soundName: String?
        get() = sp.getString("soundName", null)
        set(v) = sp.edit().putString("soundName", v).apply()

    /** イヤホン未接続時にスピーカーで鳴らすか (false なら振動のみ) */
    var speakerFallback: Boolean
        get() = sp.getBoolean("speakerFallback", false)
        set(v) = sp.edit().putBoolean("speakerFallback", v).apply()
}
