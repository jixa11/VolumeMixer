package io.github.volumemixer.helper

import kotlin.math.abs
import kotlin.math.ln

/**
 * Samsung's per-app volume takes a level 0..100, but its loudness curve is steep (level 50 is
 * already -22 dB). These are the linear gains the system applies for levels 1..100, read from
 * `dumpsys media.audio_flinger` ("l_multi_sound_key") on a Galaxy A42 (Android 12).
 * We map our slider so that it means the same everywhere: 50% = half amplitude (-6 dB).
 */
object SamsungCurve {
    private val GAIN = floatArrayOf(
        3.4546194E-4f, 7.086361E-4f, 0.0010904305f, 0.0014918001f, 0.0019137482f, 0.0023573302f, 
        0.002823655f, 0.0033138888f, 0.0038292573f, 0.0043710493f, 0.00494062f, 0.005539393f, 
        0.0061688656f, 0.006830612f, 0.007526287f, 0.00825763f, 0.00902647f, 0.009834728f, 
        0.010684428f, 0.011577692f, 0.012516755f, 0.013503964f, 0.01454179f, 0.015632825f, 
        0.016779799f, 0.017985579f, 0.019253181f, 0.020585775f, 0.021986693f, 0.023459436f, 
        0.02500769f, 0.026635323f, 0.028346406f, 0.03014522f, 0.03203626f, 0.034024257f, 
        0.03611418f, 0.038311254f, 0.04062098f, 0.043049123f, 0.04560176f, 0.048285272f, 
        0.051106375f, 0.054072116f, 0.057189915f, 0.060467567f, 0.06391326f, 0.06753563f, 
        0.07134372f, 0.07534705f, 0.07955564f, 0.08398001f, 0.08863121f, 0.093520895f, 
        0.09866128f, 0.10406521f, 0.10974621f, 0.115718484f, 0.121996954f, 0.12859733f, 
        0.13553612f, 0.14283067f, 0.15049922f, 0.15856095f, 0.167036f, 0.17594558f, 
        0.18531196f, 0.19515857f, 0.20551002f, 0.21639222f, 0.22783235f, 0.23985901f, 
        0.25250232f, 0.26579386f, 0.27976686f, 0.29445627f, 0.30989882f, 0.32613313f, 
        0.3431998f, 0.3611415f, 0.38000306f, 0.3998317f, 0.42067698f, 0.442591f, 
        0.4656286f, 0.48984736f, 0.51530784f, 0.54207367f, 0.5702119f, 0.5997927f, 
        0.6308902f, 0.6635821f, 0.6979501f, 0.73408026f, 0.77206284f, 0.8119928f, 
        0.85397005f, 0.8980995f, 0.9444915f, 1.0f, 
    )

    /** Our slider percent (0..100) -> Samsung level (0..100) with the closest loudness. */
    fun levelFor(percent: Int): Int {
        if (percent <= 0) return 0
        if (percent >= 100) return 100
        val target = ln(percent / 100.0)
        var best = 1
        for (i in GAIN.indices) {
            if (abs(ln(GAIN[i].toDouble()) - target) < abs(ln(GAIN[best - 1].toDouble()) - target)) best = i + 1
        }
        return best
    }
}
