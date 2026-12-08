package io.github.volumemixer.helper

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Talks to [Helper] over 127.0.0.1. Every call blocks briefly, so call from a background
 * thread, except [set], which is fire-and-forget (latest value per app wins).
 */
object HelperClient {
    private const val TAG = "HelperClient"
    private const val PREFS = "helper"

    data class Status(val running: Boolean, val version: Int, val perAppVolume: Boolean)

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "helper-io").apply { isDaemon = true } }
    private val lock = Any()
    private var socket: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null

    private val pending = LinkedHashMap<Int, Int>() // uid -> percent, not yet sent
    private var draining = false

    /** Path of the start script, readable by `adb shell`. */
    fun scriptPath(context: Context): String = File(context.getExternalFilesDir(null), "start.sh").absolutePath

    /** One command that grants DUMP and starts the helper (both survive until reboot / forever). */
    fun startCommand(context: Context): String = "adb shell sh ${scriptPath(context)}"

    /** Same, for running on the phone itself (LADB, Shizuku's aShell ...). */
    fun localCommand(context: Context): String = "sh ${scriptPath(context)}"

    /** (Re)writes start.sh. The APK path changes on every update, so it is looked up when run. */
    fun writeScript(context: Context) {
        val pkg = context.packageName
        val script = """
            |#!/system/bin/sh
            |# Volume Mixer: lets the app find every playing app and control its volume.
            |pm grant $pkg android.permission.DUMP 2>/dev/null
            |APK=${'$'}(pm path $pkg | head -n 1 | cut -d: -f2)
            |if [ -z "${'$'}APK" ]; then echo "Volume Mixer is not installed"; exit 1; fi
            |nohup app_process -Djava.class.path="${'$'}APK" /system/bin ${Helper::class.java.name} >/dev/null 2>&1 &
            |echo "Volume Mixer: done. You can close this window."
            |""".trimMargin()
        try {
            val dir = context.getExternalFilesDir(null) ?: return
            File(dir, "start.sh").writeText(script)
        } catch (e: Exception) {
            Log.w(TAG, "could not write start.sh", e)
        }
    }

    /** Blocking. Returns null if the helper isn't running. */
    fun status(): Status? {
        val reply = request("PING") ?: return null
        val parts = reply.split(' ')
        if (parts.firstOrNull() != "OK") return null
        return Status(true, parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2) == "1")
    }

    /** Blocking. UIDs of apps that have a running process, or null if unknown. */
    fun runningUids(): Set<Int>? {
        val reply = request("PROCS") ?: return null
        if (!reply.startsWith("OK")) return null
        return reply.removePrefix("OK").trim().split(',').mapNotNull { it.toIntOrNull() }.toSet()
    }

    /** Queues a volume change; rapid slider moves collapse into the latest value. */
    fun set(uid: Int, percent: Int) {
        synchronized(pending) {
            pending.remove(uid)
            pending[uid] = percent
            if (draining) return
            draining = true
        }
        io.execute(::drain)
    }

    private fun drain() {
        while (true) {
            val (uid, percent) = synchronized(pending) {
                val first = pending.entries.firstOrNull()
                if (first == null) {
                    draining = false
                    return
                }
                pending.remove(first.key)
                first.key to first.value
            }
            val reply = request("SET $uid ${SamsungCurve.levelFor(percent)}")
            if (reply != "OK") Log.w(TAG, "SET $uid $percent -> $reply")
        }
    }

    /** Remembered so the setup step isn't shown again on phones without per-app volume. */
    fun rememberSupport(context: Context, perAppVolume: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("api", if (perAppVolume) 1 else 0).apply()
    }

    /** null = never seen the helper, so unknown. */
    fun knownSupport(context: Context): Boolean? =
        when (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("api", -1)) {
            1 -> true
            0 -> false
            else -> null
        }

    private fun request(line: String): String? = synchronized(lock) {
        repeat(2) { attempt ->
            try {
                if (socket == null) connect()
                writer!!.apply { write(line); newLine(); flush() }
                return reader!!.readLine() ?: throw java.io.EOFException()
            } catch (e: Exception) {
                close()
                if (attempt == 1) return null
            }
        }
        null
    }

    private fun connect() {
        val s = Socket()
        s.connect(InetSocketAddress("127.0.0.1", Helper.PORT), 300)
        s.soTimeout = 1500
        s.tcpNoDelay = true
        socket = s
        reader = s.getInputStream().bufferedReader()
        writer = s.getOutputStream().bufferedWriter()
    }

    private fun close() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        reader = null
        writer = null
    }
}
