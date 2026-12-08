package io.github.volumemixer.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * In-app language. Persian is the default whatever the phone's language is;
 * the user can switch to English from the top bar.
 */
object AppLocale {
    private const val PREFS = "volumes"
    private const val KEY = "lang"
    const val PERSIAN = "fa"
    const val ENGLISH = "en"

    /** The user's choice; until they pick one, Persian on Persian phones and English elsewhere. */
    fun current(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: systemDefault()

    private fun systemDefault(): String =
        if (Locale.getDefault().language == PERSIAN) PERSIAN else ENGLISH

    fun set(context: Context, lang: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, lang).apply()
    }

    /** A context whose resources use the chosen language and layout direction. */
    fun wrap(base: Context): Context {
        val locale = Locale.forLanguageTag(current(base))
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
