package io.github.volumemixer.audio

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import io.github.volumemixer.helper.HelperClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide state: which apps make sound, and how their volume is controlled.
 * All methods must be called on the main thread.
 *
 * Two ways to control an app:
 *  - Helper (best): the system's own per-app volume, through [HelperClient]. Covers every
 *    sound of the app, instantly, even while it is silent.
 *  - Effects (fallback): a volume effect attached to each audio session we can see.
 */
object MixerEngine {
    enum class Source { BROADCAST, SCAN }

    enum class ScanState { NOT_GRANTED, WORKING, BLOCKED }

    data class AppAudio(
        val packageName: String,
        val label: String,
        val volume: Int,
        val muted: Boolean,
        val activeSessions: Int,
        /** Making sound now, or running and heard recently: worth showing in the popup. */
        val running: Boolean,
        val unsupported: Boolean,
        /** Only partial control (equalizer fallback): can't go fully silent. */
        val limited: Boolean = false,
        /** What the system said when it refused; shown for bug reports. */
        val error: String? = null,
    )

    private class Tracked(val pkg: String, val source: Source, val gain: SessionGain)

    private lateinit var appContext: Context
    lateinit var store: VolumeStore
        private set

    private val tracked = LinkedHashMap<Int, Tracked>() // sessionId -> owner + effect
    private val labels = HashMap<String, String>()
    private val uids = HashMap<String, Int>()
    private val lastHeard = HashMap<String, Long>() // pkg -> elapsedRealtime

    /** UIDs with a live process, from the helper; null = unknown (helper not running). */
    private var aliveUids: Set<Int>? = null

    private val _apps = MutableStateFlow<List<AppAudio>>(emptyList())
    val apps: StateFlow<List<AppAudio>> = _apps.asStateFlow()

    private val _scanState = MutableStateFlow(ScanState.NOT_GRANTED)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    private val _helperActive = MutableStateFlow(false)
    /** True while the system per-app volume is in use. */
    val helperActive: StateFlow<Boolean> = _helperActive.asStateFlow()

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        store = VolumeStore(appContext)
        publish()
    }

    fun onSessionOpened(pkg: String, sessionId: Int, source: Source) {
        if (sessionId <= 0 || pkg == appContext.packageName) return
        lastHeard[pkg] = SystemClock.elapsedRealtime()
        val existing = tracked[sessionId]
        // Same player announced again: keep it, unless last time failed (then try again).
        if (existing != null && existing.pkg == pkg && !existing.gain.failed) return
        existing?.gain?.release()
        val t = Tracked(pkg, source, SessionGain(sessionId))
        tracked[sessionId] = t
        applyEffect(t)
        publish()
    }

    fun onSessionClosed(sessionId: Int) {
        tracked.remove(sessionId)?.gain?.release() ?: return
        publish()
    }

    /** Replace the set of sessions found by [DumpsysScanner]. null = scan was refused. */
    fun syncScanned(players: List<DumpsysScanner.Player>?) {
        if (players == null) {
            _scanState.value = ScanState.BLOCKED
            return
        }
        _scanState.value = ScanState.WORKING
        val now = SystemClock.elapsedRealtime()
        val found = players.associate { it.sessionId to it.uid }
        tracked.entries
            .filter { it.value.source == Source.SCAN && it.key !in found }
            .map { it.key }
            .forEach { id -> tracked.remove(id)?.gain?.release() }
        val pm = appContext.packageManager
        for ((sessionId, uid) in found) {
            val known = tracked[sessionId]
            if (known != null) {
                lastHeard[known.pkg] = now
                continue
            }
            val pkg = pm.getPackagesForUid(uid)?.firstOrNull() ?: continue
            if (pkg == appContext.packageName) continue
            uids[pkg] = uid
            lastHeard[pkg] = now
            val t = Tracked(pkg, Source.SCAN, SessionGain(sessionId))
            tracked[sessionId] = t
            applyEffect(t)
        }
        publish()
    }

    fun markScanNotGranted() {
        _scanState.value = ScanState.NOT_GRANTED
    }

    /**
     * Called by the service after asking the helper. [active] = system per-app volume usable;
     * [alive] = apps with a running process (null if unknown).
     */
    fun onHelperState(active: Boolean, alive: Set<Int>?) {
        aliveUids = alive
        if (active != _helperActive.value) {
            _helperActive.value = active
            if (active) {
                // Hand everything over to the system volume: drop effects, push saved levels.
                tracked.values.forEach { it.gain.release() }
                store.customized().forEach { pkg -> uidOf(pkg)?.let { HelperClient.set(it, store.effective(pkg)) } }
            } else {
                tracked.values.forEach(::applyEffect)
            }
        }
        publish()
    }

    fun setVolume(pkg: String, percent: Int) {
        store.setVolume(pkg, percent)
        applyTo(pkg)
    }

    fun setMuted(pkg: String, muted: Boolean) {
        store.setMuted(pkg, muted)
        applyTo(pkg)
    }

    private fun applyTo(pkg: String) {
        if (_helperActive.value) {
            uidOf(pkg)?.let { HelperClient.set(it, store.effective(pkg)) }
        } else {
            tracked.values.filter { it.pkg == pkg }.forEach(::applyEffect)
        }
        publish()
    }

    private fun applyEffect(t: Tracked) {
        if (_helperActive.value) t.gain.release() else t.gain.apply(store.effective(t.pkg))
    }

    /** One line per tracked session, for logs and bug reports. */
    fun debugDump(): String = tracked.entries.joinToString(
        "\n", prefix = "helper=${_helperActive.value} alive=${aliveUids?.size} sessions=${tracked.size}\n"
    ) { (id, t) ->
        "  session=$id pkg=${t.pkg} src=${t.source} vol=${store.effective(t.pkg)} " +
            "backend=${t.gain.backendName} failed=${t.gain.failed} limited=${t.gain.limited} error=${t.gain.error}"
    } + "\n  apps=" + _apps.value.joinToString { "${it.packageName}(${it.volume}${if (it.running) ",run" else ""}${if (it.activeSessions > 0) ",play" else ""})" }

    /** Everything back to normal volume (service stopped). */
    fun releaseAll() {
        tracked.values.forEach { it.gain.release() }
        tracked.clear()
        if (_helperActive.value) {
            store.customized().forEach { pkg -> uidOf(pkg)?.let { HelperClient.set(it, 100) } }
            _helperActive.value = false
        }
        aliveUids = null
        publish()
    }

    private fun isRunning(pkg: String, playing: Boolean, now: Long): Boolean {
        if (playing) return true
        val heard = lastHeard[pkg] ?: return false
        val alive = aliveUids
        return if (alive != null) {
            uidOf(pkg) in alive // as long as the app's process lives
        } else {
            now - heard < RECENT_MS // can't see processes: keep it for a while after it went quiet
        }
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        val byPkg = tracked.values.groupBy { it.pkg }
        val helper = _helperActive.value
        // Forget quiet apps that have exited, so the list doesn't grow forever.
        lastHeard.keys.retainAll { it in byPkg || isRunning(it, false, now) }
        val packages = byPkg.keys + lastHeard.keys + store.customized()
        _apps.value = packages.map { pkg ->
            val sessions = byPkg[pkg].orEmpty()
            AppAudio(
                packageName = pkg,
                label = label(pkg),
                volume = store.volume(pkg),
                muted = store.muted(pkg),
                activeSessions = sessions.size,
                running = isRunning(pkg, sessions.isNotEmpty(), now),
                unsupported = !helper && sessions.isNotEmpty() && sessions.all { it.gain.failed },
                limited = !helper && sessions.any { it.gain.limited } && sessions.all { it.gain.limited || it.gain.failed },
                error = if (helper) null else sessions.firstNotNullOfOrNull { it.gain.error },
            )
        }.sortedWith(
            compareByDescending<AppAudio> { it.activeSessions > 0 }
                .thenByDescending { it.running }
                .thenBy { it.label.lowercase() }
        )
    }

    private fun uidOf(pkg: String): Int? = uids[pkg] ?: try {
        appContext.packageManager.getApplicationInfo(pkg, 0).uid.also { uids[pkg] = it }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun label(pkg: String): String = labels.getOrPut(pkg) {
        try {
            val pm = appContext.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    private const val RECENT_MS = 10 * 60_000L
}
