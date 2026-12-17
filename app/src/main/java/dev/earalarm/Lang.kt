package dev.earalarm

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * アプリ内の言語設定。
 * - Android 13 以降: システムのアプリ別言語 (LocaleManager) を使う。端末の設定画面とも連動する。
 * - Android 12 以前: 設定を保存し、各画面・サービスの Context に言語を当てる。
 */
object Lang {
    /** "" は端末の設定に従う */
    val TAGS = listOf("", "en", "ja")

    fun current(context: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            if (locales.isEmpty) "" else locales[0].language
        } else {
            Prefs(context).language
        }

    fun set(activity: Activity, tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // 画面はシステムが作り直す
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            Prefs(activity).language = tag
            activity.recreate()
        }
    }

    /** Android 12 以前用: attachBaseContext で使う */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = Prefs(base).language
        if (tag.isEmpty()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        return base.createConfigurationContext(config)
    }

    /** 今の画面で使われている言語 */
    fun locale(context: Context): Locale = context.resources.configuration.locales[0]
}
