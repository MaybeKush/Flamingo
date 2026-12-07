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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
                val decoded: Decoded = decode(song, onProgress) ?: return@withContext null
                // Skipped tracks bail out here, a half-done waveform never gets cached
                ensureActive()
                // One with holes is still shown, it just gets another try next time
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

    // Shared by the segment decoders, each one only touches its own buckets (plus a frame or two
    // of spill over)
    private class Loudness {
        private val sumSquares = DoubleArray(BUCKETS)
        private val counts = LongArray(BUCKETS)

        @Synchronized
        fun add(bucket: Int, sum: Double, count: Long) {
            sumSquares[bucket] += sum
            counts[bucket] += count
        }

        @Synchronized
        fun levels(): FloatArray =
            FloatArray(BUCKETS) {
                if (counts[it] == 0L) 0f
                else {
                    // Absolute loudness (dBFS), no per-track normalizing so quiet parts stay low
                    val db: Double = 10 * log10(max(sumSquares[it] / counts[it], 1e-10))
                    ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
                }
            }
    }

    private fun probeDurationUs(song: Song): Long? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, song.uri, null)
            for (i in 0 until extractor.trackCount) {
                val format: MediaFormat = extractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") != true) continue
                val durationUs: Long =
                    if (format.containsKey(MediaFormat.KEY_DURATION))
                        format.getLong(MediaFormat.KEY_DURATION)
                    else song.durationMs * 1000
                return durationUs.takeIf { it > 0 }
            }
            return null
        } catch (e: Exception) {
            return null
        } finally {
            extractor.release()
        }
    }

    // The file is cut in a few parts decoded side by side. Reading the file is what takes the time
    // (skipping frames still reads them), so more readers = faster
    private suspend fun decode(song: Song, onProgress: ((FloatArray) -> Unit)?): Decoded? =
        coroutineScope {
            val durationUs: Long = probeDurationUs(song) ?: return@coroutineScope null
            val segments: Int = if (durationUs >= SEGMENT_MIN_US) SEGMENTS else 1
            val loudness = Loudness()
            val results: List<Boolean> =
                (0 until segments)
                    .map { index ->
                        async(Dispatchers.IO) {
                            decodeSegment(
                                song,
                                index * BUCKETS / segments,
                                (index + 1) * BUCKETS / segments,
                                durationUs,
                                loudness,
                                this,
                                onProgress,
                            )
                        }
                    }
                    .awaitAll()
            val levels: FloatArray = loudness.levels()
            if (levels.max() <= 0f) null else Decoded(levels, results.all { it })
        }

    // Only a few frames at the start of each bucket get decoded, the rest are skipped with
    // advance(), coz seeking + flushing per bucket was the slow part. False if it broke halfway
    private fun decodeSegment(
        song: Song,
        startBucket: Int,
        endBucket: Int,
        durationUs: Long,
        loudness: Loudness,
        scope: CoroutineScope,
        onProgress: ((FloatArray) -> Unit)?,
    ): Boolean {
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
            if (track < 0 || format == null) return false
            extractor.selectTrack(track)
            if (startBucket > 0)
                extractor.seekTo(
                    startBucket * durationUs / BUCKETS,
                    MediaExtractor.SEEK_TO_PREVIOUS_SYNC,
                )
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val seen = IntArray(BUCKETS)
            val info = MediaCodec.BufferInfo()
            var floatPcm = false

            fun bucketOf(timeUs: Long): Int =
                (timeUs * BUCKETS / durationUs).toInt().coerceIn(0, BUCKETS - 1)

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
                            var sum = 0.0
                            val count: Int
                            if (floatPcm) {
                                val floats = buffer.asFloatBuffer()
                                for (i in 0 until floats.limit()) {
                                    val v = floats.get(i).toDouble()
                                    sum += v * v
                                }
                                count = floats.limit()
                            } else {
                                val shorts = buffer.asShortBuffer()
                                for (i in 0 until shorts.limit()) {
                                    val v = shorts.get(i) / 32768.0
                                    sum += v * v
                                }
                                count = shorts.limit()
                            }
                            loudness.add(bucket, sum, count.toLong())
                        }
                    }
                    val ended: Boolean = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(out, false)
                    if (ended) return true
                }
            }

            var currentBucket = -1
            var fedInBucket = 0
            var lastReported: Int = startBucket
            while (true) {
                if (!scope.isActive) return false
                val time: Long = extractor.sampleTime
                if (time < 0) break
                val bucket: Int = bucketOf(time)
                // Next part's job
                if (bucket >= endBucket) break
                if (bucket != currentBucket) {
                    currentBucket = bucket
                    fedInBucket = 0
                    // Show what we have so far every few buckets
                    if (onProgress != null && bucket - lastReported >= PROGRESS_EVERY) {
                        lastReported = bucket
                        onProgress(loudness.levels())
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
            return true
        } catch (e: Exception) {
            return false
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
        private const val SEGMENTS = 4
        // Under this one reader is enough
        private const val SEGMENT_MIN_US = 40_000_000L
        private val UNSAFE_CHARS = Regex("[^A-Za-z0-9-]")
    }
}
