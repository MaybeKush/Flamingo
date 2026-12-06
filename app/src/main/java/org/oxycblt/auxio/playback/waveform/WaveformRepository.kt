/*
 * Copyright (c) 2026 Auxio Project
 * WaveformRepository.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.waveform

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.Song

@Singleton
class WaveformRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val cacheDir = File(context.cacheDir, "waveforms").apply { mkdirs() }

    // Peaks are 0..1, one per bucket. Null if the file can't be decoded
    suspend fun get(song: Song): FloatArray? =
        withContext(Dispatchers.IO) {
            val cacheFile = File(cacheDir, song.uid.toString().replace(Regex("[^A-Za-z0-9-]"), "_"))
            if (cacheFile.exists() && cacheFile.length() == BUCKETS.toLong())
                return@withContext cacheFile.readBytes().let { bytes ->
                    FloatArray(BUCKETS) { (bytes[it].toInt() and 0xFF) / 255f }
                }
            val peaks = decode(song) ?: return@withContext null
            cacheFile.writeBytes(ByteArray(BUCKETS) { (peaks[it] * 255f).toInt().toByte() })
            peaks
        }

    private fun decode(song: Song): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, song.uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                if (candidate.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    format = candidate
                    break
                }
            }
            if (track < 0 || format == null) return null
            extractor.selectTrack(track)
            val durationUs =
                if (format.containsKey(MediaFormat.KEY_DURATION))
                    format.getLong(MediaFormat.KEY_DURATION)
                else song.durationMs * 1000
            if (durationUs <= 0) return null
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val peaks = FloatArray(BUCKETS)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                index,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (out >= 0) {
                    if (info.size > 0) {
                        val shorts = codec.getOutputBuffer(out)!!.asShortBuffer()
                        var max = 0
                        // Stride to keep decode cheap on long files
                        var i = 0
                        while (i < shorts.limit()) {
                            val v = abs(shorts.get(i).toInt())
                            if (v > max) max = v
                            i += 4
                        }
                        val bucket =
                            ((info.presentationTimeUs.toDouble() / durationUs) * BUCKETS)
                                .toInt()
                                .coerceIn(0, BUCKETS - 1)
                        val level = max / 32768f
                        if (level > peaks[bucket]) peaks[bucket] = level
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            val top = peaks.max()
            if (top <= 0f) return null
            // sqrt so quiet parts stay visible
            return FloatArray(BUCKETS) { sqrt(peaks[it] / top) }
        } catch (e: Exception) {
            return null
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (e: Exception) {}
            extractor.release()
        }
    }

    companion object {
        const val BUCKETS = 200
        private const val TIMEOUT_US = 10_000L
    }
}
