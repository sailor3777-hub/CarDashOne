package carboncan.app

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Язык приложения: выбранный в меню, иначе язык телефона, иначе английский. Надписи экранов — в assets/lang.js. */
object Lang {
    val all = listOf("ru", "de", "en")
    private fun prefs(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE)
    fun code(c: Context): String = prefs(c).getString("lang", null) ?: Locale.getDefault().language.takeIf { it in all } ?: "en"
    fun set(c: Context, code: String) = prefs(c).edit().putString("lang", code).apply()
    fun text(c: Context, id: Int): String = c.createConfigurationContext(Configuration(c.resources.configuration).apply { setLocale(Locale.forLanguageTag(code(c))) }).getString(id)
}
