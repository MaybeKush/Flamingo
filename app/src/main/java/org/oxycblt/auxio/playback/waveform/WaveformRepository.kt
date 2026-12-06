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
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.log10
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.Song

@Singleton
class WaveformRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val cacheDir = File(context.cacheDir, "waveforms2")
    private val __scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // One decoder at a time, so a prefetch never fights the visible song or playback for CPU
    private val __decodeLock = Mutex()
    private var __prefetchJob: Job? = null
    private var __prefetchUid: Any? = null

    init {
        __scope.launch {
            cacheDir.mkdirs()
            // Old ones were normalized and squashed
            File(context.cacheDir, "waveforms").deleteRecursively()
        }
    }

    // Peaks are 0..1, one per bucket. Null if the file can't be decoded
    suspend fun get(song: Song): FloatArray? {
        // The visible song wins over a background prefetch of some other song
        if (__prefetchUid != song.uid) __prefetchJob?.cancel()
        return load(song)
    }

    /** Decode [song] in the background so it's ready when it starts playing. */
    fun prefetch(song: Song) {
        __prefetchJob?.cancel()
        __prefetchUid = song.uid
        __prefetchJob = __scope.launch { load(song) }
    }

    private suspend fun load(song: Song): FloatArray? =
        withContext(Dispatchers.IO) {
            val cacheFile = cacheFileOf(song)
            readCache(cacheFile)?.let {
                return@withContext it
            }
            __decodeLock.withLock {
                // Might have been decoded while we waited
                readCache(cacheFile)?.let {
                    return@withContext it
                }
                val decoded: Decoded = decode(song, this@withContext) ?: return@withContext null
                // Skipped tracks bail out here, a half-done waveform never gets cached
                ensureActive()
                if (decoded.complete)
                    runCatching {
                        cacheDir.mkdirs()
                        cacheFile.writeBytes(
                            ByteArray(BUCKETS) { (decoded.levels[it] * 255f).toInt().toByte() },
                        )
                    }
                decoded.levels
            }
        }

    private fun cacheFileOf(song: Song) =
        File(cacheDir, song.uid.toString().replace(UNSAFE_CHARS, "_"))

    private fun readCache(cacheFile: File): FloatArray? {
        if (!cacheFile.exists() || cacheFile.length() != BUCKETS.toLong()) return null
        val bytes: ByteArray = cacheFile.readBytes()
        return FloatArray(BUCKETS) { (bytes[it].toInt() and 0xFF) / 255f }
    }

    private class Decoded(val levels: FloatArray, val complete: Boolean)

    // Samples a few frames around each bucket instead of decoding the whole file
    private fun decode(song: Song, scope: CoroutineScope): Decoded? {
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
            val levels = FloatArray(BUCKETS)
            val info = MediaCodec.BufferInfo()
            val startedAt: Long = System.nanoTime()
            var floatPcm = false
            var complete = true
            for (bucket in 0 until BUCKETS) {
                if (!scope.isActive) return null
                // Coz a slow file shouldn't hold the seekbar hostage, rest stays flat
                if (System.nanoTime() - startedAt > TIME_BUDGET_NS) {
                    complete = false
                    break
                }
                // Middle of the bucket
                extractor.seekTo(
                    ((bucket + 0.5) * durationUs / BUCKETS).toLong(),
                    MediaExtractor.SEEK_TO_PREVIOUS_SYNC,
                )
                codec.flush()
                var fed = 0
                var got = 0
                var guard = 0
                var sumSquares = 0.0
                var count = 0L
                while (got < WARMUP_FRAMES + MEASURE_FRAMES && guard++ < 60) {
                    if (fed < FEED_FRAMES) {
                        val index = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (index >= 0) {
                            val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, 0)
                                fed = FEED_FRAMES
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                                fed++
                            }
                        }
                    }
                    val out = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat: MediaFormat = codec.outputFormat
                        // Some decoders hand out float samples instead of 16 bit ones
                        floatPcm =
                            outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                                    AudioFormat.ENCODING_PCM_FLOAT
                    } else if (out >= 0) {
                        if (info.size > 0) {
                            got++
                            // First frames after a seek are decoder warmup
                            if (got > WARMUP_FRAMES) {
                                val buffer = codec.getOutputBuffer(out)!!
                                if (floatPcm) {
                                    val floats = buffer.asFloatBuffer()
                                    for (i in 0 until floats.limit()) {
                                        val v = floats.get(i).toDouble()
                                        sumSquares += v * v
                                    }
                                    count += floats.limit()
                                } else {
                                    val shorts = buffer.asShortBuffer()
                                    for (i in 0 until shorts.limit()) {
                                        val v = shorts.get(i) / 32768.0
                                        sumSquares += v * v
                                    }
                                    count += shorts.limit()
                                }
                            }
                        }
                        codec.releaseOutputBuffer(out, false)
                    }
                }
                if (count > 0) {
                    // Absolute loudness (dBFS), no per-track normalizing so quiet parts stay low
                    val db: Double = 10 * log10(max(sumSquares / count, 1e-10))
                    levels[bucket] = ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
                }
            }
            if (levels.max() <= 0f) return null
            return Decoded(levels, complete)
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
        private const val TIMEOUT_US = 5_000L
        private const val FEED_FRAMES = 6
        private const val WARMUP_FRAMES = 2
        private const val MEASURE_FRAMES = 3
        private const val FLOOR_DB = -45.0
        private const val TIME_BUDGET_NS = 6_000_000_000L
        private val UNSAFE_CHARS = Regex("[^A-Za-z0-9-]")
    }
}
