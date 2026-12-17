package dev.earalarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean,
    /** アラーム中のメディア音量 (最大値に対する%) */
    val volume: Int = 60,
    val vibrate: Boolean = true,
    /** スヌーズの間隔 (分)。0 ならスヌーズなし */
    val snoozeMinutes: Int = 5,
    /** アラーム音に使う音声ファイル (null なら端末のアラーム音) */
    val soundUri: String? = null,
    val soundName: String? = null,
    /** イヤホン未接続時にスピーカーで鳴らすか (false なら振動のみ) */
    val speakerFallback: Boolean = false,
) {
    companion object {
        val SNOOZE_CHOICES = listOf(0, 5, 10, 15)
    }
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("alarm", Context.MODE_PRIVATE)

    /** アラーム一覧 (時刻順) */
    var alarms: List<Alarm>
        get() {
            val raw = sp.getString("alarms", null) ?: return migrateSingleAlarm()
            val arr = JSONArray(raw)
            // 設定項目がない (旧バージョンの) アラームは、以前の共通設定を引き継ぐ
            return (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Alarm(
                    id = o.getInt("id"),
                    hour = o.getInt("hour"),
                    minute = o.getInt("minute"),
                    enabled = o.getBoolean("enabled"),
                    volume = o.optInt("volume", sp.getInt("volume", 60)),
                    vibrate = o.optBoolean("vibrate", true),
                    snoozeMinutes = o.optInt("snoozeMinutes", 5),
                    soundUri = when {
                        !o.has("soundUri") -> sp.getString("soundUri", null)
                        o.isNull("soundUri") -> null
                        else -> o.getString("soundUri")
                    },
                    soundName = when {
                        !o.has("soundUri") -> sp.getString("soundName", null)
                        o.isNull("soundUri") -> null
                        else -> o.optString("soundName").takeIf { it.isNotEmpty() }
                    },
                    speakerFallback = o.optBoolean("speakerFallback", sp.getBoolean("speakerFallback", false)),
                )
            }
        }
        set(v) {
            val arr = JSONArray()
            v.sortedWith(compareBy({ it.hour }, { it.minute })).forEach {
                val o = JSONObject()
                    .put("id", it.id).put("hour", it.hour).put("minute", it.minute)
                    .put("enabled", it.enabled).put("volume", it.volume).put("vibrate", it.vibrate)
                    .put("snoozeMinutes", it.snoozeMinutes).put("speakerFallback", it.speakerFallback)
                if (it.soundUri != null) {
                    o.put("soundUri", it.soundUri).put("soundName", it.soundName ?: "")
                } else {
                    // 「端末のアラーム音」を選んだことを明示 (旧共通設定を引き継がないように)
                    o.put("soundUri", JSONObject.NULL)
                }
                arr.put(o)
            }
            sp.edit().putString("alarms", arr.toString()).apply()
        }

    fun alarm(id: Int): Alarm? = alarms.find { it.id == id }

    fun upsert(alarm: Alarm) {
        alarms = alarms.filter { it.id != alarm.id } + alarm
    }

    fun remove(id: Int) {
        alarms = alarms.filter { it.id != id }
    }

    fun newId(): Int = (alarms.maxOfOrNull { it.id } ?: 0) + 1

    /** 1件だけだった旧バージョンの設定を一覧形式へ移す */
    private fun migrateSingleAlarm(): List<Alarm> {
        val list = if (sp.contains("hour")) {
            listOf(
                Alarm(
                    id = 1,
                    hour = sp.getInt("hour", 7),
                    minute = sp.getInt("minute", 0),
                    enabled = sp.getBoolean("enabled", false),
                    volume = sp.getInt("volume", 60),
                    soundUri = sp.getString("soundUri", null),
                    soundName = sp.getString("soundName", null),
                    speakerFallback = sp.getBoolean("speakerFallback", false),
                )
            )
        } else {
            emptyList()
        }
        alarms = list
        sp.edit().remove("hour").remove("minute").remove("enabled").apply()
        return list
    }

    /** アプリの言語 ("" は端末の設定)。Android 12 以前でのみ使う */
    var language: String
        get() = sp.getString("language", "") ?: ""
        set(v) = sp.edit().putString("language", v).apply()

    /** スヌーズ中のアラームID (なければ -1) */
    var snoozeId: Int
        get() = sp.getInt("snoozeId", -1)
        set(v) = sp.edit().putInt("snoozeId", v).apply()
}
