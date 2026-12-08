package io.github.volumemixer.helper

import android.system.Os
import java.io.File
import java.io.IOException
import java.lang.reflect.Method
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Tiny background process started once over ADB (see start.sh written by [HelperClient]):
 *   app_process -Djava.class.path=<our apk> /system/bin io.github.volumemixer.helper.Helper
 *
 * It runs as the "shell" user, which on Samsung phones may call the system's per-app volume
 * (AudioService.setAppVolume) — the same feature Samsung's Sound Assistant uses. That volume is
 * applied by the system to EVERY sound of an app, instantly, whether it is playing or not.
 * Ordinary apps are refused ("Not allowed to audio routing"), hence this helper.
 *
 * It listens on 127.0.0.1:[PORT] and only answers our own app. Text protocol, one line each:
 *   PING            -> OK <version> <1 if per-app volume exists, else 0>
 *   SET <uid> <0..100>  -> OK | ERR <why>     (0 = muted)
 *   PROCS           -> OK <uid>,<uid>,...    (apps that currently have a running process)
 * It lives until the phone restarts.
 */
object Helper {
    const val PORT = 47613
    const val VERSION = 1
    private const val OUR_PACKAGE = "io.github.volumemixer"

    @JvmStatic
    fun main(args: Array<String>) {
        val server = try {
            ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))
        } catch (e: IOException) {
            println("Volume Mixer helper is already running.")
            return
        }
        println("Volume Mixer helper started.")
        val audio = AppVolumeApi()
        while (true) {
            val socket = try { server.accept() } catch (e: IOException) { continue }
            thread(isDaemon = true) { serve(socket, audio) }
        }
    }

    private fun serve(socket: Socket, audio: AppVolumeApi) = socket.use { s ->
        if (!fromOurApp(s)) return@use
        val reader = s.getInputStream().bufferedReader()
        val writer = s.getOutputStream().bufferedWriter()
        while (true) {
            val line = reader.readLine() ?: break
            val reply = try {
                handle(line.trim().split(' '), audio)
            } catch (e: Throwable) {
                "ERR ${(e.cause ?: e).toString().replace('\n', ' ').take(200)}"
            }
            writer.write(reply)
            writer.newLine()
            writer.flush()
        }
    }

    private fun handle(cmd: List<String>, audio: AppVolumeApi): String = when (cmd[0]) {
        "PING" -> "OK $VERSION ${if (audio.available) 1 else 0}"
        "SET" -> {
            audio.set(cmd[1].toInt(), cmd[2].toInt().coerceIn(0, 100))
            "OK"
        }
        "PROCS" -> "OK " + runningAppUids().joinToString(",")
        else -> "ERR unknown command"
    }

    private fun runningAppUids(): Set<Int> {
        val uids = HashSet<Int>()
        File("/proc").list()?.forEach { name ->
            if (name.isNotEmpty() && name.all(Char::isDigit)) {
                try {
                    val uid = Os.stat("/proc/$name").st_uid
                    if (uid % 100_000 >= 10_000) uids += uid
                } catch (_: Exception) {
                }
            }
        }
        return uids
    }

    // --------------------------------------------------------------- caller check

    @Volatile private var ourUid = -1

    /** Looks up which app opened the connection (in /proc/net/tcp*) and accepts only ours. */
    private fun fromOurApp(s: Socket): Boolean {
        if (ourUid < 0) ourUid = lookupOurUid()
        if (ourUid < 0) return true // can't tell on this phone: don't lock ourselves out
        val peerUid = listOf("/proc/net/tcp", "/proc/net/tcp6").firstNotNullOfOrNull { uidOfLocalPort(it, s.port) }
            ?: return true
        return peerUid == ourUid
    }

    private fun uidOfLocalPort(table: String, port: Int): Int? = try {
        val hexPort = ":%04X".format(port)
        File(table).readLines().drop(1).firstNotNullOfOrNull { row ->
            val cols = row.trim().split(Regex("\\s+"))
            if (cols.size > 7 && cols[1].endsWith(hexPort) && cols[2].endsWith(":%04X".format(PORT))) cols[7].toIntOrNull() else null
        }
    } catch (_: Exception) {
        null
    }

    private fun lookupOurUid(): Int = try {
        val p = ProcessBuilder("pm", "list", "packages", "-U", OUR_PACKAGE).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        Regex("""package:${Regex.escape(OUR_PACKAGE)} uid:(\d+)""").find(out)?.groupValues?.get(1)?.toInt() ?: -1
    } catch (_: Exception) {
        -1
    }
}

/** Reflection wrapper around Samsung's hidden IAudioService.setAppVolume / setAppMute. */
private class AppVolumeApi {
    private val service: Any?
    private val setVolume: Method?
    private val setMute: Method?
    private val isMute: Method?

    init {
        var svc: Any? = null
        var sv: Method? = null
        var sm: Method? = null
        var im: Method? = null
        try {
            val binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String::class.java).invoke(null, "audio")
            svc = Class.forName("android.media.IAudioService\$Stub")
                .getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder)
            val k = svc!!.javaClass
            sv = k.getMethod("setAppVolume", Int::class.java, Int::class.java, String::class.java)
            sm = k.getMethod("setAppMute", Int::class.java, Boolean::class.java, String::class.java)
            im = k.getMethod("isAppMute", Int::class.java)
        } catch (_: Throwable) {
        }
        service = svc
        setVolume = sv
        setMute = sm
        isMute = im
    }

    val available get() = service != null && setVolume != null && setMute != null

    fun set(uid: Int, percent: Int) {
        check(available) { "per-app volume not available on this phone" }
        if (percent == 0) {
            setMute!!.invoke(service, uid, true, CALLER)
            return
        }
        if (isMute?.invoke(service, uid) == true) setMute!!.invoke(service, uid, false, CALLER)
        setVolume!!.invoke(service, uid, percent, CALLER)
    }

    companion object {
        private const val CALLER = "com.android.shell"
    }
}
