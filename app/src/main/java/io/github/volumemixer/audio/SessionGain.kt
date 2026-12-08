package io.github.volumemixer.audio

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.util.Log
import kotlin.math.log10

/**
 * Controls the loudness of one audio session (= one player inside another app) by attaching
 * an audio effect to it. This is the same public mechanism equalizer apps use; no root needed.
 *
 * Several ways are tried, best first, because phone makers ship different effect libraries:
 *  1. DynamicsProcessing, input gain only (exact volume, full mute)
 *  2. DynamicsProcessing with the device's default setup
 *  3. Equalizer with every band lowered (works almost everywhere, but only down to about -15 dB)
 */
class SessionGain(val sessionId: Int) {

    private interface Backend {
        fun setDb(db: Float)
        fun release()
    }

    private class DynamicsBackend(val dp: DynamicsProcessing) : Backend {
        override fun setDb(db: Float) {
            check(dp.hasControl()) { "another app controls this audio (equalizer?)" }
            dp.setInputGainAllChannelsTo(db)
            if (!dp.enabled) dp.setEnabled(true)
        }

        override fun release() = dp.release()
    }

    private class EqualizerBackend(val eq: Equalizer) : Backend {
        private val minLevel = eq.bandLevelRange[0] // millibels, e.g. -1500

        override fun setDb(db: Float) {
            check(eq.hasControl()) { "another app controls this audio (equalizer?)" }
            val level = (db * 100).toInt().coerceIn(minLevel.toInt(), 0).toShort()
            for (band in 0 until eq.numberOfBands) eq.setBandLevel(band.toShort(), level)
            if (!eq.enabled) eq.setEnabled(true)
        }

        override fun release() = eq.release()
    }

    private val factories: List<Pair<String, () -> Backend>> = listOf(
        "dynamics" to {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                false, 0, // pre-EQ off
                false, 0, // multi-band compressor off
                false, 0, // post-EQ off
                false,    // limiter off
            ).build()
            DynamicsBackend(DynamicsProcessing(PRIORITY, sessionId, config))
        },
        "dynamics-default" to { DynamicsBackend(DynamicsProcessing(PRIORITY, sessionId, null)) },
        "equalizer" to { EqualizerBackend(Equalizer(PRIORITY, sessionId)) },
    )

    private var backend: Backend? = null
    private var nextFactory = 0

    /** Every way failed; [error] says why. */
    var failed = false
        private set

    /** Only the equalizer fallback works: volume goes down to about 18%, not to silence. */
    var limited = false
        private set

    /** Which way is in use ("dynamics", "dynamics-default", "equalizer"), for diagnostics. */
    var backendName: String? = null
        private set

    /** Why the system refused, shown to the user so it can be reported. */
    var error: String? = null
        private set

    fun apply(percent: Int) {
        if (failed) return
        // Don't touch the app's audio until the user actually lowers it.
        if (percent >= 100 && backend == null) return
        val db = percentToDb(percent)
        while (true) {
            val b = backend ?: createNext() ?: return
            try {
                b.setDb(db)
                return
            } catch (e: Exception) {
                remember(e)
                safeRelease(b)
                backend = null
            }
        }
    }

    private fun createNext(): Backend? {
        while (nextFactory < factories.size) {
            val (name, create) = factories[nextFactory++]
            try {
                val b = create()
                limited = name == "equalizer"
                backendName = name
                backend = b
                Log.i(TAG, "Session $sessionId: using $name")
                return b
            } catch (e: Throwable) {
                remember(e)
            }
        }
        failed = true
        return null
    }

    private fun remember(e: Throwable) {
        Log.w(TAG, "Session $sessionId", e)
        error = "${e.javaClass.simpleName}: ${e.message}".take(160)
    }

    private fun safeRelease(b: Backend) {
        try {
            b.release()
        } catch (_: Exception) {
        }
    }

    /** Detach the effect. A later [apply] starts over from the best way. */
    fun release() {
        backend?.let(::safeRelease)
        backend = null
        nextFactory = 0
        failed = false
    }

    companion object {
        private const val TAG = "SessionGain"
        // Higher than typical equalizer apps so our gain wins if both attach to a session.
        private const val PRIORITY = 1000
        private const val MUTE_DB = -96f


        /** Perceived-amplitude mapping: 50% = -6 dB, 20% = -14 dB, 0% = silent. */
        fun percentToDb(percent: Int): Float =
            if (percent <= 0) MUTE_DB else (20 * log10(percent.coerceAtMost(100) / 100f))
    }
}
