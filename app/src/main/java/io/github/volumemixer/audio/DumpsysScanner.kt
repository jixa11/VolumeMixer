package io.github.volumemixer.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process

/**
 * Finds the audio session of EVERY playing app (games included) by reading `dumpsys audio`.
 * Needs android.permission.DUMP, which a normal app can't get at install time, but the user
 * can grant it once over ADB:  adb shell pm grant <package> android.permission.DUMP
 */
object DumpsysScanner {
    data class Player(val uid: Int, val sessionId: Int)

    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

    fun grantCommand(context: Context): String =
        "adb shell pm grant ${context.packageName} android.permission.DUMP"

    /** Runs dumpsys. Returns null if the system refused. Call from a background thread. */
    fun scan(): List<Player>? {
        val process = ProcessBuilder("dumpsys", "audio").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        if (text.contains("Permission Denial")) return null
        return parse(text)
    }

    private val UID = Regex("""\bu/pid:(\d+)/""")
    private val SESSION = Regex("""\bsession(?:Id)?:(\d+)""")
    private val STATE = Regex("""\bstate:(\w+)""")

    /**
     * The live player list sits under a "players:" line (the event log further down has
     * similar-looking lines about players that are long gone, so it must not be read).
     * Line formats seen in the wild:
     *   AudioPlaybackConfiguration piid:95 deviceId:0 type:android.media.AudioTrack u/pid:10073/2306 state:started attr:... sessionId:1225
     *   ID:23 -- type:android.media.AudioTrack -- u/pid:10209/13544 -- state:started -- attr:... -- session:2233
     */
    fun parse(text: String): List<Player> {
        val all = text.lines()
        val start = all.indexOfFirst { it.trim() == "players:" }
        val lines = if (start >= 0) {
            all.asSequence().drop(start + 1).takeWhile { line ->
                !line.contains("ducked players") && !line.contains("muted player") &&
                    (line.isEmpty() || line[0].isWhitespace())
            }
        } else {
            all.asSequence().filter { it.trimStart().startsWith("AudioPlaybackConfiguration") }
        }
        val myUid = Process.myUid()
        return lines.mapNotNull { line ->
            val uid = UID.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            val session = SESSION.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            val state = STATE.find(line)?.groupValues?.get(1)
            when {
                session <= 0 -> null
                state == "released" -> null
                uid == myUid -> null
                uid % 100_000 < Process.FIRST_APPLICATION_UID -> null // system sounds
                else -> Player(uid, session)
            }
        }.distinctBy { it.sessionId }.toList()
    }
}
