/*
 * Copyright (c) 2026 Auxio Project
 * EqualizerAudioProcessor.kt is part of Auxio.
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

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.exp

/** The equalizer, run on 16-bit PCM. Sits after ReplayGain in the chain. */
@OptIn(UnstableApi::class)
class EqualizerAudioProcessor @Inject constructor(private val settings: EqualizerSettings) :
    BaseAudioProcessor() {
    private var __sampleRate = 0
    private var __channels = 0
    private var __seen: EqProfile? = null
    private var __bypass = true
    private var __width = 1.0
    private var __left = 1.0
    private var __right = 1.0
    private var __limit = 1.0
    private var __release = 0.0
    // All flat arrays, R8 once crashed on nested ones here
    private val __coefs = DoubleArray(EQ_FILTERS * 5)
    private val __used = IntArray(EQ_FILTERS)
    private var __usedCount = 0
    // x1 x2 y1 y2 for each filter of each channel
    private var __state = DoubleArray(0)
    private var __frame = DoubleArray(0)

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT)
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        __sampleRate = inputAudioFormat.sampleRate
        __channels = inputAudioFormat.channelCount
        __state = DoubleArray(__channels * EQ_FILTERS * 4)
        __frame = DoubleArray(__channels)
        // Lets go over about a fifth of a second
        __release = 1 - exp(-1.0 / (0.2 * __sampleRate))
        __seen = null
        __limit = 1.0
        // A good moment to notice the output changed
        settings.refreshDevice()
    }

    private fun refresh(profile: EqProfile) {
        __seen = profile
        __bypass =
            !profile.enabled ||
                (profile.nodes.all { it.db == 0f } &&
                    profile.bassDb == 0f &&
                    profile.trebleDb == 0f &&
                    profile.multiplier == 1f &&
                    profile.balance == 0f &&
                    profile.width == 1f &&
                    !profile.mono)
        __width = if (profile.mono) 0.0 else profile.width.toDouble()
        __left = (1f - profile.balance).coerceAtMost(1f).toDouble()
        __right = (1f + profile.balance).coerceAtMost(1f).toDouble()
        __usedCount = buildEqFilters(profile, __sampleRate, __coefs, __used)
        // Idle filters must not come back with old audio in them
        for (slot in 0 until EQ_FILTERS) {
            if (!__bypass && (0 until __usedCount).any { __used[it] == slot }) continue
            for (channel in 0 until __channels) {
                val s: Int = (channel * EQ_FILTERS + slot) * 4
                __state.fill(0.0, s, s + 4)
            }
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val profile: EqProfile = settings.active
        if (profile !== __seen) refresh(profile)
        val pos: Int = inputBuffer.position()
        val limit: Int = inputBuffer.limit()
        val out: ByteBuffer = replaceOutputBuffer(limit - pos)
        if (__bypass) {
            out.put(inputBuffer.slice())
            inputBuffer.position(limit)
            out.flip()
            return
        }

        var i: Int = pos
        while (i + __channels * 2 <= limit) {
            for (channel in 0 until __channels) {
                val low: Int = inputBuffer.get(i).toInt() and 0xFF
                val high: Int = inputBuffer.get(i + 1).toInt().shl(8)
                val sample: Double = (high or low).toShort() * profile.multiplier.toDouble()
                __frame[channel] = filter(sample, channel)
                i += 2
            }
            if (__channels == 2) stereo()
            if (profile.limiter) applyLimiter()
            for (sample in __frame) {
                val clamped: Int =
                    sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out.put(clamped.toByte())
                out.put(clamped.shr(8).toByte())
            }
        }
        inputBuffer.position(limit)
        out.flip()
    }

    private fun filter(input: Double, channel: Int): Double {
        var sample: Double = input
        for (n in 0 until __usedCount) {
            val slot: Int = __used[n]
            val c: Int = slot * 5
            val s: Int = (channel * EQ_FILTERS + slot) * 4
            val y: Double =
                __coefs[c] * sample +
                    __coefs[c + 1] * __state[s] +
                    __coefs[c + 2] * __state[s + 1] -
                    __coefs[c + 3] * __state[s + 2] -
                    __coefs[c + 4] * __state[s + 3]
            __state[s + 1] = __state[s]
            __state[s] = sample
            __state[s + 3] = __state[s + 2]
            __state[s + 2] = y
            sample = y
        }
        return sample
    }

    private fun stereo() {
        val middle: Double = (__frame[0] + __frame[1]) / 2
        val side: Double = (__frame[0] - __frame[1]) / 2 * __width
        __frame[0] = (middle + side) * __left
        __frame[1] = (middle - side) * __right
    }

    // Turns down just the loud moments instead of chopping them off
    private fun applyLimiter() {
        var peak = 0.0
        for (sample in __frame) peak = maxOf(peak, abs(sample))
        __limit += (1 - __limit) * __release
        if (peak * __limit > Short.MAX_VALUE) __limit = Short.MAX_VALUE / peak
        for (channel in __frame.indices) __frame[channel] *= __limit
    }
}
