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
    suspend fun get(song: Song, onProgress: ((FloatArray) -> Unit)? = null): FloatArray? {
        // The visible song wins over a background prefetch of some other song
        if (__prefetchUid != song.uid) __prefetchJob?.cancel()
        return load(song, onProgress)
    }

    /** Decode [song] in the background so it's ready when it starts playing. */
    fun prefetch(song: Song) {
        __prefetchJob?.cancel()
        __prefetchUid = song.uid
        __prefetchJob = __scope.launch { load(song, null) }
    }

    private suspend fun load(song: Song, onProgress: ((FloatArray) -> Unit)?): FloatArray? =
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
                val levels: FloatArray =
                    decode(song, this@withContext, onProgress) ?: return@withContext null
                // Skipped tracks bail out here, a half-done waveform never gets cached
                ensureActive()
                runCatching {
                    cacheDir.mkdirs()
                    cacheFile.writeBytes(
                        ByteArray(BUCKETS) { (levels[it] * 255f).toInt().toByte() },
                    )
                }
                levels
            }
        }

    private fun cacheFileOf(song: Song) =
        File(cacheDir, song.uid.toString().replace(UNSAFE_CHARS, "_"))

    private fun readCache(cacheFile: File): FloatArray? {
        if (!cacheFile.exists() || cacheFile.length() != BUCKETS.toLong()) return null
        val bytes: ByteArray = cacheFile.readBytes()
        return FloatArray(BUCKETS) { (bytes[it].toInt() and 0xFF) / 255f }
    }

    // One straight pass over the file. Only a few frames at the start of each bucket get decoded,
    // the rest are skipped with advance(), coz seeking + flushing per bucket was the slow part
    private fun decode(
        song: Song,
        scope: CoroutineScope,
        onProgress: ((FloatArray) -> Unit)?,
    ): FloatArray? {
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
            val sumSquares = DoubleArray(BUCKETS)
            val counts = LongArray(BUCKETS)
            val seen = IntArray(BUCKETS)
            val info = MediaCodec.BufferInfo()
            var floatPcm = false

            fun bucketOf(timeUs: Long): Int =
                (timeUs * BUCKETS / durationUs).toInt().coerceIn(0, BUCKETS - 1)

            fun levelsNow(): FloatArray =
                FloatArray(BUCKETS) {
                    if (counts[it] == 0L) 0f
                    else {
                        // Absolute loudness (dBFS), no per-track normalizing so quiet parts stay
                        // low
                        val db: Double = 10 * log10(max(sumSquares[it] / counts[it], 1e-10))
                        ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
                    }
                }

            // Returns true once the decoder reported the end of the stream
            fun drain(): Boolean {
                while (true) {
                    val out = codec.dequeueOutputBuffer(info, 0)
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat: MediaFormat = codec.outputFormat
                        // Some decoders hand out float samples instead of 16 bit ones
                        floatPcm =
                            outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                                    AudioFormat.ENCODING_PCM_FLOAT
                        continue
                    }
                    if (out < 0) return false
                    if (info.size > 0) {
                        val bucket: Int = bucketOf(info.presentationTimeUs)
                        seen[bucket]++
                        // First frames after a jump are decoder warmup
                        if (seen[bucket] > WARMUP_FRAMES) {
                            val buffer = codec.getOutputBuffer(out)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            if (floatPcm) {
                                val floats = buffer.asFloatBuffer()
                                var sum = 0.0
                                for (i in 0 until floats.limit()) {
                                    val v = floats.get(i).toDouble()
                                    sum += v * v
                                }
                                sumSquares[bucket] += sum
                                counts[bucket] += floats.limit().toLong()
                            } else {
                                val shorts = buffer.asShortBuffer()
                                var sum = 0.0
                                for (i in 0 until shorts.limit()) {
                                    val v = shorts.get(i) / 32768.0
                                    sum += v * v
                                }
                                sumSquares[bucket] += sum
                                counts[bucket] += shorts.limit().toLong()
                            }
                        }
                    }
                    val ended: Boolean = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(out, false)
                    if (ended) return true
                }
            }

            var currentBucket = -1
            var fedInBucket = 0
            var lastReported = -1
            while (true) {
                if (!scope.isActive) return null
                val time: Long = extractor.sampleTime
                if (time < 0) break
                val bucket: Int = bucketOf(time)
                if (bucket != currentBucket) {
                    currentBucket = bucket
                    fedInBucket = 0
                    // Show what we have so far every few buckets
                    if (onProgress != null && bucket - lastReported >= PROGRESS_EVERY) {
                        lastReported = bucket
                        onProgress(levelsNow())
                    }
                }
                if (fedInBucket >= FEED_FRAMES) {
                    extractor.advance()
                    continue
                }
                val index: Int = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val size: Int = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, 0)
                        break
                    }
                    codec.queueInputBuffer(index, 0, size, time, 0)
                    extractor.advance()
                    fedInBucket++
                }
                drain()
            }
            // Flush the tail
            var endIndex = -1
            var tries = 0
            while (endIndex < 0 && tries++ < 20) endIndex =
                codec.dequeueInputBuffer(TIMEOUT_US).also { if (it < 0) drain() }
            if (endIndex >= 0)
                codec.queueInputBuffer(endIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            tries = 0
            while (tries++ < 40 && scope.isActive && !drain()) Thread.sleep(5)

            val levels: FloatArray = levelsNow()
            if (levels.max() <= 0f) return null
            return levels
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
        private const val FEED_FRAMES = 8
        private const val WARMUP_FRAMES = 2
        private const val PROGRESS_EVERY = 10
        private const val FLOOR_DB = -45.0
        private val UNSAFE_CHARS = Regex("[^A-Za-z0-9-]")
    }
}
