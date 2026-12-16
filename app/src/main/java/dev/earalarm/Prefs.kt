package dev.earalarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Alarm(val id: Int, val hour: Int, val minute: Int, val enabled: Boolean)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("alarm", Context.MODE_PRIVATE)

    /** アラーム一覧 (時刻順) */
    var alarms: List<Alarm>
        get() {
            val raw = sp.getString("alarms", null) ?: return migrateSingleAlarm()
            val arr = JSONArray(raw)
            return (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Alarm(o.getInt("id"), o.getInt("hour"), o.getInt("minute"), o.getBoolean("enabled"))
            }
        }
        set(v) {
            val arr = JSONArray()
            v.sortedWith(compareBy({ it.hour }, { it.minute })).forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("hour", it.hour)
                        .put("minute", it.minute).put("enabled", it.enabled)
                )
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
            listOf(Alarm(1, sp.getInt("hour", 7), sp.getInt("minute", 0), sp.getBoolean("enabled", false)))
        } else {
            emptyList()
        }
        alarms = list
        sp.edit().remove("hour").remove("minute").remove("enabled").apply()
        return list
    }

    /** スヌーズ中のアラームID (なければ -1) */
    var snoozeId: Int
        get() = sp.getInt("snoozeId", -1)
        set(v) = sp.edit().putInt("snoozeId", v).apply()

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
