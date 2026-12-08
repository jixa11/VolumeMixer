package io.github.volumemixer.audio

import android.content.Context

/** Remembers each app's volume (0..100) and mute flag, keyed by package name. */
class VolumeStore(context: Context) {
    private val prefs = context.getSharedPreferences("volumes", Context.MODE_PRIVATE)

    fun volume(pkg: String): Int = prefs.getInt("v:$pkg", 100)
    fun muted(pkg: String): Boolean = prefs.getBoolean("m:$pkg", false)
    fun effective(pkg: String): Int = if (muted(pkg)) 0 else volume(pkg)

    fun setVolume(pkg: String, percent: Int) {
        prefs.edit().putInt("v:$pkg", percent.coerceIn(0, 100)).putBoolean("m:$pkg", false).apply()
    }

    fun setMuted(pkg: String, muted: Boolean) {
        prefs.edit().putBoolean("m:$pkg", muted).apply()
    }

    /** Packages whose setting differs from the default (100%, not muted). */
    fun customized(): Set<String> =
        prefs.all.keys
            .filter { it.startsWith("v:") || it.startsWith("m:") }
            .map { it.substring(2) }
            .filter { volume(it) != 100 || muted(it) }
            .toSet()

    /** Show our popup when the volume keys are pressed (needs the accessibility service). */
    var popupEnabled: Boolean
        get() = prefs.getBoolean("popup_enabled", true)
        set(value) = prefs.edit().putBoolean("popup_enabled", value).apply()

    var serviceEnabled: Boolean
        get() = prefs.getBoolean("service_enabled", true)
        set(value) = prefs.edit().putBoolean("service_enabled", value).apply()
}
