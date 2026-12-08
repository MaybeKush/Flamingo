/*
 * Copyright (c) 2026 Auxio Project
 * EqMath.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.playback.eq

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Ends of the graph, always at 0 dB
const val EQ_LOW_HZ = 20.0
const val EQ_HIGH_HZ = 20000.0

// 19 half octave bands from 31 Hz to 16 kHz, then the bass and treble shelves
private const val BANDS = 19
const val EQ_FILTERS = BANDS + 2

/** The curve on the graph: smooth through every point without overshooting any. */
class EqCurve(nodes: List<EqNode>) {
    private val __xs = DoubleArray(nodes.size + 2)
    private val __ys = DoubleArray(nodes.size + 2)
    private val __slopes = DoubleArray(nodes.size + 2)

    init {
        __xs[0] = log2(EQ_LOW_HZ)
        __xs[__xs.lastIndex] = log2(EQ_HIGH_HZ)
        nodes.forEachIndexed { i, node ->
            __xs[i + 1] = log2(node.hz.toDouble())
            __ys[i + 1] = node.db.toDouble()
        }
        // Monotone cubic (Fritsch-Carlson), flat at peaks, dips and both ends
        for (i in 1 until __xs.lastIndex) {
            val before: Double = __xs[i] - __xs[i - 1]
            val after: Double = __xs[i + 1] - __xs[i]
            val left: Double = (__ys[i] - __ys[i - 1]) / before
            val right: Double = (__ys[i + 1] - __ys[i]) / after
            if (left * right <= 0) continue
            val leftWeight: Double = 2 * after + before
            val rightWeight: Double = after + 2 * before
            __slopes[i] = (leftWeight + rightWeight) / (leftWeight / left + rightWeight / right)
        }
    }

    fun at(hz: Double): Double {
        val x: Double = log2(hz)
        if (x <= __xs.first() || x >= __xs.last()) return 0.0
        var i = 0
        while (x > __xs[i + 1]) i++
        val width: Double = __xs[i + 1] - __xs[i]
        val t: Double = (x - __xs[i]) / width
        val t2: Double = t * t
        val t3: Double = t2 * t
        return (2 * t3 - 3 * t2 + 1) * __ys[i] +
            (t3 - 2 * t2 + t) * width * __slopes[i] +
            (-2 * t3 + 3 * t2) * __ys[i + 1] +
            (t3 - t2) * width * __slopes[i + 1]
    }
}

/**
 * Turns a profile into biquads, written as b0 b1 b2 a1 a2 per slot.
 *
 * @return How many slots do something, their numbers are put in [used].
 */
fun buildEqFilters(
    profile: EqProfile,
    sampleRate: Int,
    coefs: DoubleArray,
    used: IntArray,
): Int {
    val curve = EqCurve(profile.nodes)
    val centers = DoubleArray(BANDS) { 31.25 * 2.0.pow(it / 2.0) }
    // Too close to nyquist to filter
    val count: Int = centers.count { it < sampleRate * 0.45 }
    val targets = DoubleArray(count) { curve.at(centers[it]) }
    val gains: DoubleArray = targets.copyOf()
    for (i in 0 until count) peaking(centers[i], gains[i], sampleRate, coefs, i)
    // Neighbouring bands add up, so nudge each one until the total lands on the curve
    repeat(8) {
        for (i in 0 until count) {
            var response = 0.0
            for (j in 0 until count) response += responseDb(coefs, j, centers[i], sampleRate)
            gains[i] = (gains[i] + targets[i] - response).coerceIn(-24.0, 24.0)
            peaking(centers[i], gains[i], sampleRate, coefs, i)
        }
    }

    var total = 0
    for (i in 0 until count) if (abs(gains[i]) > 0.05) used[total++] = i
    if (profile.bassDb != 0f) {
        shelf(100.0, profile.bassDb.toDouble(), false, sampleRate, coefs, BANDS)
        used[total++] = BANDS
    }
    if (profile.trebleDb != 0f && 8000.0 < sampleRate * 0.45) {
        shelf(8000.0, profile.trebleDb.toDouble(), true, sampleRate, coefs, BANDS + 1)
        used[total++] = BANDS + 1
    }
    return total
}

private fun peaking(hz: Double, db: Double, sampleRate: Int, coefs: DoubleArray, slot: Int) {
    val a: Double = 10.0.pow(db / 40.0)
    val w: Double = 2 * PI * hz / sampleRate
    val alpha: Double = sin(w) / (2 * 2.0)
    val a0: Double = 1 + alpha / a
    val at: Int = slot * 5
    coefs[at] = (1 + alpha * a) / a0
    coefs[at + 1] = -2 * cos(w) / a0
    coefs[at + 2] = (1 - alpha * a) / a0
    coefs[at + 3] = -2 * cos(w) / a0
    coefs[at + 4] = (1 - alpha / a) / a0
}

private fun shelf(
    hz: Double,
    db: Double,
    high: Boolean,
    sampleRate: Int,
    coefs: DoubleArray,
    slot: Int,
) {
    val a: Double = 10.0.pow(db / 40.0)
    val w: Double = 2 * PI * hz / sampleRate
    // A high shelf is a low shelf with these two signs flipped
    val side: Double = if (high) -1.0 else 1.0
    val c: Double = cos(w) * side
    val k: Double = 2 * sqrt(a) * sin(w) / sqrt(2.0)
    val a0: Double = (a + 1) + (a - 1) * c + k
    val at: Int = slot * 5
    coefs[at] = a * ((a + 1) - (a - 1) * c + k) / a0
    coefs[at + 1] = side * 2 * a * ((a - 1) - (a + 1) * c) / a0
    coefs[at + 2] = a * ((a + 1) - (a - 1) * c - k) / a0
    coefs[at + 3] = side * -2 * ((a - 1) + (a + 1) * c) / a0
    coefs[at + 4] = ((a + 1) + (a - 1) * c - k) / a0
}

private fun responseDb(coefs: DoubleArray, slot: Int, hz: Double, sampleRate: Int): Double {
    val at: Int = slot * 5
    val b0: Double = coefs[at]
    val b1: Double = coefs[at + 1]
    val b2: Double = coefs[at + 2]
    val a1: Double = coefs[at + 3]
    val a2: Double = coefs[at + 4]
    val w: Double = 2 * PI * hz / sampleRate
    val one: Double = cos(w)
    val two: Double = cos(2 * w)
    val top: Double =
        b0 * b0 + b1 * b1 + b2 * b2 + 2 * (b0 * b1 + b1 * b2) * one + 2 * b0 * b2 * two
    val bottom: Double = 1 + a1 * a1 + a2 * a2 + 2 * (a1 + a1 * a2) * one + 2 * a2 * two
    return 10 * log10(top / bottom)
}
