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

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Peaking-filter equalizer plus preamp, run on 16-bit PCM. Sits after ReplayGain in the chain. */
@OptIn(UnstableApi::class)
class EqualizerAudioProcessor @Inject constructor(private val settings: EqualizerSettings) :
    BaseAudioProcessor() {
    private var __sampleRate = 0
    private var __channels = 0
    private var __seenVersion = -1
    private var __preamp = 1f
    private var __bypass = true
    // [band][b0,b1,b2,a1,a2]
    private val __coefs: Array<DoubleArray> = newBands(EqualizerSettings.BAND_COUNT, 5)
    // [channel][band][x1,x2,y1,y2]
    private var __state: Array<Array<DoubleArray>> = emptyArray()

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT)
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        __sampleRate = inputAudioFormat.sampleRate
        __channels = inputAudioFormat.channelCount
        __state =
            Array<Array<DoubleArray>>(__channels) { newBands(EqualizerSettings.BAND_COUNT, 4) }
        __seenVersion = -1
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        for (channel in __state) for (band in channel) java.util.Arrays.fill(band, 0.0)
    }

    private fun refresh() {
        __seenVersion = settings.version
        val gains = settings.gainsDb
        __preamp = 10f.pow(settings.preampDb / 20f)
        __bypass = !settings.enabled || (settings.preampDb == 0f && gains.all { it == 0f })
        for (band in 0 until EqualizerSettings.BAND_COUNT) {
            val hz = EqualizerSettings.BAND_HZ[band].toDouble()
            val c = __coefs[band]
            // Band too close to nyquist, leave it flat
            if (gains[band] == 0f || hz >= __sampleRate * 0.45) {
                c[0] = 1.0
                c[1] = 0.0
                c[2] = 0.0
                c[3] = 0.0
                c[4] = 0.0
                continue
            }
            val a = 10.0.pow(gains[band] / 40.0)
            val w0 = 2 * PI * hz / __sampleRate
            val alpha = sin(w0) / (2 * Q)
            val a0 = 1 + alpha / a
            c[0] = (1 + alpha * a) / a0
            c[1] = -2 * cos(w0) / a0
            c[2] = (1 - alpha * a) / a0
            c[3] = -2 * cos(w0) / a0
            c[4] = (1 - alpha / a) / a0
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (settings.version != __seenVersion) refresh()
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val out = replaceOutputBuffer(limit - pos)
        if (__bypass) {
            out.put(inputBuffer.slice())
            inputBuffer.position(limit)
            out.flip()
            return
        }

        var channel = 0
        var i = pos
        while (i < limit) {
            var sample =
                (inputBuffer.get(i + 1).toInt().shl(8) or (inputBuffer.get(i).toInt() and 0xFF))
                    .toShort()
                    .toDouble()
            sample *= __preamp
            sample = runBands(sample, __state[channel])
            val clamped = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.put(clamped.toByte())
            out.put(clamped.shr(8).toByte())
            channel = (channel + 1) % __channels
            i += 2
        }
        inputBuffer.position(limit)
        out.flip()
    }

    private fun runBands(input: Double, states: Array<DoubleArray>): Double {
        var sample: Double = input
        for (band in 0 until EqualizerSettings.BAND_COUNT) {
            val c: DoubleArray = __coefs[band]
            val s: DoubleArray = states[band]
            val y: Double = c[0] * sample + c[1] * s[0] + c[2] * s[1] - c[3] * s[2] - c[4] * s[3]
            s[1] = s[0]
            s[0] = sample
            s[3] = s[2]
            s[2] = y
            sample = y
        }
        return sample
    }

    private fun newBands(count: Int, size: Int): Array<DoubleArray> {
        val bands: Array<DoubleArray> = Array(count) { DoubleArray(0) }
        for (i in 0 until count) bands[i] = DoubleArray(size)
        return bands
    }

    private companion object {
        const val Q = 1.0
    }
}
