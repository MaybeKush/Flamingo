/*
 * Copyright (c) 2026 Auxio Project
 * LoudnessMeter.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.normalize

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

/**
 * ITU-R BS.1770 loudness of a whole song. The loudest blocks are thrown out on top of the usual
 * gates, so a short blast or glitch can't drag the song down.
 */
class LoudnessMeter(sampleRate: Int, private val channels: Int) {
    private val shelf: DoubleArray = shelfCoefs(sampleRate)
    private val highPass: DoubleArray = highPassCoefs(sampleRate)
    private val stepFrames: Int = sampleRate / 10
    // Two filters with two memory values each, per channel
    private val __memory = Array(channels) { DoubleArray(4) }
    private val __steps = ArrayList<Double>()
    private var __sum = 0.0
    private var __frames = 0

    fun add(data: ByteBuffer, floatPcm: Boolean) {
        val floats = if (floatPcm) data.asFloatBuffer() else null
        val shorts = if (floatPcm) null else data.asShortBuffer()
        val samples: Int = floats?.remaining() ?: shorts!!.remaining()
        var i = 0
        while (i + channels <= samples) {
            for (c in 0 until channels) {
                val x: Double =
                    if (floats != null) floats.get(i + c).toDouble()
                    else shorts!!.get(i + c) / 32768.0
                val z: DoubleArray = __memory[c]
                val y: Double = shelf[0] * x + z[0]
                z[0] = shelf[1] * x - shelf[3] * y + z[1]
                z[1] = shelf[2] * x - shelf[4] * y
                val out: Double = highPass[0] * y + z[2]
                z[2] = highPass[1] * y - highPass[3] * out + z[3]
                z[3] = highPass[2] * y - highPass[4] * out
                // Channels add up, only frames get averaged
                __sum += out * out
            }
            i += channels
            if (++__frames == stepFrames) {
                __steps.add(__sum / stepFrames)
                __sum = 0.0
                __frames = 0
            }
        }
    }

    /** The dB to add to reach the target, null if there's too little audio to tell. */
    fun gain(): Float? {
        if (__steps.size < STEPS_PER_BLOCK) return null
        // 400ms blocks, a new one every 100ms
        val blocks: List<Double> =
            (0..__steps.size - STEPS_PER_BLOCK)
                .map { start ->
                    var sum = 0.0
                    for (i in start until start + STEPS_PER_BLOCK) sum += __steps[i]
                    sum / STEPS_PER_BLOCK
                }
                .filter { it > SILENCE }
                .sorted()
        // Silent all the way through, leave it alone
        if (blocks.isEmpty()) return 0f
        val outliers: Int = max(GLITCH_BLOCKS, blocks.size * 3 / 100).coerceAtMost(blocks.size / 5)
        val kept: List<Double> = blocks.subList(0, blocks.size - outliers)
        // Quiet stretches more than 10 LU under the rest don't count either
        val gate: Double = kept.average() * 0.1
        val loudness: Double = -0.691 + 10 * log10(kept.filter { it >= gate }.average())
        return (TARGET_LUFS - loudness).coerceIn(-MAX_CUT_DB, MAX_BOOST_DB).toFloat()
    }

    // K-weighting, worked out for the real sample rate the way libebur128 does it
    private fun shelfCoefs(sampleRate: Int): DoubleArray {
        val k: Double = tan(PI * 1681.974450955533 / sampleRate)
        val q = 0.7071752369554196
        val high: Double = 10.0.pow(3.999843853973347 / 20)
        val band: Double = high.pow(0.4996667741545416)
        val a0: Double = 1 + k / q + k * k
        return doubleArrayOf(
            (high + band * k / q + k * k) / a0,
            2 * (k * k - high) / a0,
            (high - band * k / q + k * k) / a0,
            2 * (k * k - 1) / a0,
            (1 - k / q + k * k) / a0,
        )
    }

    private fun highPassCoefs(sampleRate: Int): DoubleArray {
        val k: Double = tan(PI * 38.13547087602444 / sampleRate)
        val q = 0.5003270373238773
        val a0: Double = 1 + k / q + k * k
        return doubleArrayOf(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    }

    private companion object {
        // Same reference as ReplayGain 2
        const val TARGET_LUFS = -18.0
        const val MAX_CUT_DB = 20.0
        const val MAX_BOOST_DB = 12.0
        const val STEPS_PER_BLOCK = 4
        // A 1 second blast touches about this many blocks
        const val GLITCH_BLOCKS = 15
        // -70 LUFS as energy
        val SILENCE: Double = 10.0.pow((-70 + 0.691) / 10)
    }
}
