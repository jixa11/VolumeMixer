package io.github.volumemixer.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.Visualizer
import android.util.Log
import io.github.volumemixer.audio.MixerEngine
import kotlin.math.log10
import kotlin.math.pow

/**
 * Test hooks, debug builds only. From a computer:
 *   adb shell am broadcast -n io.github.volumemixer/.debug.DebugReceiver -a io.github.volumemixer.DEBUG_SET --es pkg com.duolingo --ei vol 20
 *   adb shell am broadcast -n io.github.volumemixer/.debug.DebugReceiver -a io.github.volumemixer.DEBUG_MEASURE --ei ms 3000
 * MEASURE reads the real loudness of everything the phone is playing (the output mix) and logs
 * it under the "VMTEST" tag, so a volume change can be checked with numbers, not by ear.
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MixerEngine.init(context)
        when (intent.action) {
            "io.github.volumemixer.DEBUG_SET" -> {
                val pkg = intent.getStringExtra("pkg") ?: return
                val vol = intent.getIntExtra("vol", 100)
                MixerEngine.setVolume(pkg, vol)
                Log.i(TAG, "SET $pkg -> $vol%")
                Log.i(TAG, MixerEngine.debugDump())
            }
            "io.github.volumemixer.DEBUG_STATE" -> Log.i(TAG, MixerEngine.debugDump())
            "io.github.volumemixer.DEBUG_PANEL" -> android.os.Handler(android.os.Looper.getMainLooper()).post {
                io.github.volumemixer.service.VolumeKeyService.current?.showPanel()
                    ?: Log.w(TAG, "volume key service is off")
            }
            // Plays a looping tone with SoundPool (session 0, like game sound effects) for "ms".
            "io.github.volumemixer.DEBUG_SOUNDPOOL" -> playSoundPool(context, intent.getIntExtra("ms", 10_000))
            "io.github.volumemixer.DEBUG_MEASURE" -> {
                val ms = intent.getIntExtra("ms", 3000)
                val label = intent.getStringExtra("label") ?: ""
                val pending = goAsync()
                Thread {
                    try {
                        Log.i(TAG, "MEASURE $label ${measure(ms)}")
                    } catch (e: Throwable) {
                        Log.w(TAG, "MEASURE failed", e)
                    } finally {
                        pending.finish()
                    }
                }.start()
            }
        }
    }

    private fun measure(ms: Int): String {
        val v = Visualizer(0) // output mix: what actually goes to the speaker
        try {
            v.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
            v.scalingMode = Visualizer.SCALING_MODE_AS_PLAYED
            v.enabled = true
            Thread.sleep(200)
            val m = Visualizer.MeasurementPeakRms()
            var energy = 0.0
            var peak = -9600
            var n = 0
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                v.getMeasurementPeakRms(m)
                energy += 10.0.pow(m.mRms / 1000.0) // mB -> power
                peak = maxOf(peak, m.mPeak)
                n++
                Thread.sleep(50)
            }
            val rmsDb = 10 * log10(energy / n)
            return "rms=%.1f dB peak=%.1f dB samples=%d".format(rmsDb, peak / 100.0, n)
        } finally {
            v.release()
        }
    }

    private fun playSoundPool(context: Context, ms: Int) {
        val wav = java.io.File(context.cacheDir, "tone.wav")
        if (!wav.exists()) wav.writeBytes(toneWav())
        val pool = android.media.SoundPool.Builder()
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            ).setMaxStreams(1).build()
        pools += pool
        pool.setOnLoadCompleteListener { p, id, _ ->
            p.play(id, 1f, 1f, 1, -1, 1f)
            Log.i(TAG, "SOUNDPOOL playing for ${ms}ms")
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ p.release(); pools -= p }, ms.toLong())
        }
        pool.load(wav.path, 1)
    }

    /** 1 s of 440 Hz, 16-bit mono 44.1 kHz, half amplitude. */
    private fun toneWav(): ByteArray {
        val rate = 44_100
        val pcm = java.nio.ByteBuffer.allocate(rate * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until rate) pcm.putShort((16_000 * kotlin.math.sin(2 * Math.PI * 440 * i / rate)).toInt().toShort())
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + rate * 2).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(rate * 2)
        return h.array() + pcm.array()
    }

    companion object {
        private const val TAG = "VMTEST"
        private val pools = mutableListOf<android.media.SoundPool>()
    }
}
