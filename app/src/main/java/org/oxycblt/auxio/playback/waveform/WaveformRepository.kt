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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.Song

@Singleton
class WaveformRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val storeDir = File(context.noBackupFilesDir, "waveforms3")
    private val __scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // One decoder at a time, so a prefetch never fights the visible song or playback for CPU
    private val __decodeLock = Mutex()
    private var __prefetchJob: Job? = null
    private var __prefetchUid: Any? = null
    private var __bulkJob: Job? = null
    private var __bulkUid: Any? = null

    private val _redraws = MutableStateFlow(0)
    val redraws: StateFlow<Int> = _redraws

    init {
        __scope.launch {
            storeDir.mkdirs()
            // They used to be in the cache, which android can empty
            val old = File(context.cacheDir, "waveforms3")
            old.listFiles()?.forEach {
                val target = File(storeDir, it.name)
                if (!target.exists()) it.renameTo(target)
            }
            old.deleteRecursively()
            // Old ones skipped frames and were squashed through a dB scale
            File(context.cacheDir, "waveforms").deleteRecursively()
            File(context.cacheDir, "waveforms2").deleteRecursively()
        }
    }

    // Peaks are 0..1, one per bucket. Null if the file can't be decoded
    suspend fun get(song: Song, onProgress: ((FloatArray) -> Unit)? = null): FloatArray? {
        // The visible song wins over a background prefetch of some other song
        if (__prefetchUid != song.uid) __prefetchJob?.cancel()
        if (__bulkUid != song.uid && readCache(cacheFileOf(song)) == null) __bulkJob?.cancel()
        return load(song, onProgress)
    }

    fun isCached(song: Song): Boolean = cacheFileOf(song).length() == BUCKETS.toLong()

    /** Throws the cached one away, whoever is showing it decodes it again. */
    fun forget(song: Song) {
        cacheFileOf(song).delete()
        _redraws.update { it + 1 }
    }

    /**
     * Caches [song] for the bulk job. True if it worked, false if the file can't be decoded, null
     * if it had to make way for the song on screen.
     */
    suspend fun cacheInBackground(song: Song): Boolean? {
        val decode: Deferred<FloatArray?> = __scope.async { load(song, null) }
        __bulkJob = decode
        __bulkUid = song.uid
        return try {
            decode.await()
            isCached(song)
        } catch (e: CancellationException) {
            decode.cancel()
            // Throws if it was the bulk job itself that got cancelled
            currentCoroutineContext().ensureActive()
            null
        } catch (e: Exception) {
            false
        }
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
                        storeDir.mkdirs()
                        cacheFile.writeBytes(
                            ByteArray(BUCKETS) { (decoded.levels[it] * 255f).toInt().toByte() },
                        )
                    }
                decoded.levels
            }
        }

    private fun cacheFileOf(song: Song) =
        File(storeDir, song.uid.toString().replace(UNSAFE_CHARS, "_"))

    private fun readCache(cacheFile: File): FloatArray? {
        if (!cacheFile.exists() || cacheFile.length() != BUCKETS.toLong()) return null
        val bytes: ByteArray = cacheFile.readBytes()
        return FloatArray(BUCKETS) { (bytes[it].toInt() and 0xFF) / 255f }
    }

    private class Decoded(val levels: FloatArray, val complete: Boolean)

    // Fixed 50ms bins by real sample time, squeezed into the buckets only at the end, so a wrong
    // duration in the header can't leave the tail empty
    private class Loudness(binCount: Int) {
        private val sumSquares = DoubleArray(binCount)
        private val counts = LongArray(binCount)
        private var __lastBin = -1

        val size: Int = binCount

        @Synchronized
        fun add(bin: Int, sum: Double, count: Long) {
            sumSquares[bin] += sum
            counts[bin] += count
            if (bin > __lastBin) __lastBin = bin
        }

        @Synchronized fun decodedBins(): Int = __lastBin + 1

        // Plain RMS on a fixed scale, a quiet song stays small and a loud one fills the bar.
        // Buckets with nothing decoded yet show [fallback] instead
        @Synchronized
        fun levels(span: Int, fallback: FloatArray? = null): FloatArray {
            val used: Int = span.coerceIn(1, size)
            return FloatArray(BUCKETS) { bucket ->
                val from: Int = bucket * used / BUCKETS
                val to: Int = max(from + 1, (bucket + 1) * used / BUCKETS).coerceAtMost(used)
                var sum = 0.0
                var count = 0L
                for (i in from until to) {
                    sum += sumSquares[i]
                    count += counts[i]
                }
                if (count == 0L) fallback?.get(bucket) ?: 0f
                else (sqrt(sum / count) / FULL_SCALE_RMS).coerceAtMost(1.0).toFloat()
            }
        }
    }

    private class Probe(val durationUs: Long, val starts: LongArray)

    // Where each parallel part really starts, so neighbours can meet exactly there
    private fun probe(song: Song): Probe? {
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
                if (durationUs <= 0) return null
                extractor.selectTrack(i)
                val parts: Int = if (durationUs >= SEGMENT_MIN_US) SEGMENTS else 1
                val starts = ArrayList<Long>()
                starts.add(0L)
                for (part in 1 until parts) {
                    extractor.seekTo(
                        part * durationUs / parts,
                        MediaExtractor.SEEK_TO_PREVIOUS_SYNC,
                    )
                    val time: Long = extractor.sampleTime
                    // Bad seeks (landing on 0 or behind the last one) just merge into the part
                    // before
                    if (time > starts.last() + MIN_PART_US) starts.add(time)
                }
                return Probe(durationUs, starts.toLongArray())
            }
            return null
        } catch (e: Exception) {
            return null
        } finally {
            extractor.release()
        }
    }

    // Every frame gets decoded, skipping frames broke the decoder state and left holes. The file is
    // cut in a few parts decoded side by side to keep it quick
    private suspend fun decode(song: Song, onProgress: ((FloatArray) -> Unit)?): Decoded? =
        coroutineScope {
            val probe: Probe = probe(song) ?: return@coroutineScope null
            // Room for a header that undersells the length
            val loudness = Loudness((probe.durationUs * 3 / 2 / BIN_US).toInt() + EXTRA_BINS)
            val expectedBins: Int = (probe.durationUs / BIN_US).toInt().coerceAtLeast(1)
            val starts: LongArray = probe.starts
            // Rough shape from a few spots shows up first, the full pass draws over it
            val preview = AtomicReference<FloatArray?>(null)
            val previewJob: Job? =
                if (onProgress != null && probe.durationUs >= SEGMENT_MIN_US)
                    launch(Dispatchers.IO) {
                        val rough: FloatArray =
                            quickPass(song, probe.durationUs, this) ?: return@launch
                        preview.set(rough)
                        onProgress(loudness.levels(expectedBins, rough))
                    }
                else null
            val results: List<Boolean> =
                starts.indices
                    .map { index ->
                        async(Dispatchers.IO) {
                            val last: Boolean = index == starts.lastIndex
                            decodeSegment(
                                song,
                                starts[index],
                                if (index == 0) 0L else starts[index] + OVERLAP_US,
                                if (last) Long.MAX_VALUE else starts[index + 1] + OVERLAP_US,
                                loudness,
                                this,
                            ) {
                                onProgress?.invoke(loudness.levels(expectedBins, preview.get()))
                            }
                        }
                    }
                    .awaitAll()
            previewJob?.cancel()
            val bins: Int = loudness.decodedBins()
            if (bins <= 0) return@coroutineScope null
            Decoded(loudness.levels(bins), results.all { it })
        }

    // Seeks to a few spots and listens to a short bit of each, a fraction of the full decode
    private fun quickPass(song: Song, durationUs: Long, scope: CoroutineScope): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, song.uri, null)
            val track: Int =
                (0 until extractor.trackCount).firstOrNull {
                    extractor
                        .getTrackFormat(it)
                        .getString(MediaFormat.KEY_MIME)
                        ?.startsWith(
                            "audio/",
                        ) == true
                } ?: return null
            val format: MediaFormat = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val decoder: MediaCodec =
                MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var floatPcm = false
            val points = FloatArray(QUICK_POINTS) { -1f }
            for (point in 0 until QUICK_POINTS) {
                if (!scope.isActive) return null
                if (point > 0) decoder.flush()
                extractor.seekTo(
                    (2L * point + 1) * durationUs / (2L * QUICK_POINTS),
                    MediaExtractor.SEEK_TO_PREVIOUS_SYNC,
                )
                val startUs: Long = extractor.sampleTime
                if (startUs < 0) continue
                // First frames after a jump are decoder warmup
                val fromUs: Long = startUs + QUICK_WARMUP_US
                val untilUs: Long = fromUs + QUICK_LISTEN_US
                var sum = 0.0
                var count = 0L
                var queued = 0
                var received = 0
                var lastQueuedUs: Long = startUs
                var lastOutUs: Long = Long.MIN_VALUE

                fun takeOutput(timeoutUs: Long): Boolean {
                    val out: Int = decoder.dequeueOutputBuffer(info, timeoutUs)
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat: MediaFormat = decoder.outputFormat
                        floatPcm =
                            outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                                    AudioFormat.ENCODING_PCM_FLOAT
                        return true
                    }
                    if (out < 0) return false
                    received++
                    val timeUs: Long = info.presentationTimeUs
                    lastOutUs = max(lastOutUs, timeUs)
                    if (info.size > 0 && timeUs >= fromUs && timeUs < untilUs) {
                        val buffer: ByteBuffer = decoder.getOutputBuffer(out)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val data: ByteBuffer = buffer.slice().order(ByteOrder.nativeOrder())
                        if (floatPcm) {
                            val floats = data.asFloatBuffer()
                            for (i in 0 until floats.remaining()) {
                                val v: Double = floats.get(i).toDouble()
                                sum += v * v
                            }
                            count += floats.remaining()
                        } else {
                            val shorts = data.asShortBuffer()
                            for (i in 0 until shorts.remaining()) {
                                val v: Double = shorts.get(i) / 32768.0
                                sum += v * v
                            }
                            count += shorts.remaining()
                        }
                    }
                    decoder.releaseOutputBuffer(out, false)
                    return true
                }

                while (scope.isActive) {
                    val time: Long = extractor.sampleTime
                    if (time < 0 || time >= untilUs) break
                    val index: Int = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val size: Int = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        // The flush before the next spot takes the unused buffer back
                        if (size < 0) break
                        decoder.queueInputBuffer(index, 0, size, time, 0)
                        queued++
                        lastQueuedUs = time
                        extractor.advance()
                    }
                    while (takeOutput(0)) {}
                }
                // Collect what's still in the decoder, the flush would throw it away
                var tries = 0
                while (
                    received < queued &&
                        lastOutUs < lastQueuedUs &&
                        tries++ < QUICK_WAIT_TRIES &&
                        scope.isActive
                ) takeOutput(TIMEOUT_US)
                if (count > 0)
                    points[point] = (sqrt(sum / count) / FULL_SCALE_RMS).coerceAtMost(1.0).toFloat()
            }
            val known: List<Int> = points.indices.filter { points[it] >= 0f }
            if (known.isEmpty()) return null
            for (i in points.indices) if (points[i] < 0f)
                points[i] = points[known.minBy { abs(it - i) }]
            // Smooth line between the spots instead of steps
            return FloatArray(BUCKETS) { bucket ->
                val pos: Float = (bucket + 0.5f) * QUICK_POINTS / BUCKETS - 0.5f
                val a: Int = pos.toInt().coerceIn(0, QUICK_POINTS - 1)
                val b: Int = (a + 1).coerceAtMost(QUICK_POINTS - 1)
                val t: Float = (pos - a).coerceIn(0f, 1f)
                points[a] + (points[b] - points[a]) * t
            }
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

    // Decodes from [seekUs] and only counts audio in [countFromUs, countUntilUs). The first bit
    // after a seek is decoder warmup, the part before covers it instead. False if it broke halfway
    private fun decodeSegment(
        song: Song,
        seekUs: Long,
        countFromUs: Long,
        countUntilUs: Long,
        loudness: Loudness,
        scope: CoroutineScope,
        onProgress: () -> Unit,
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
            if (seekUs > 0) extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var floatPcm = false
            var channels: Int =
                if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                else 2
            var sampleRate: Int =
                if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                    format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                else 44100
            var lastReportUs: Long = seekUs

            // Splits a buffer into bins by each frame's own time, a long buffer can span several
            fun measure(buffer: ByteBuffer, startUs: Long) {
                val samples: Int = if (floatPcm) buffer.remaining() / 4 else buffer.remaining() / 2
                val step: Int = channels.coerceAtLeast(1)
                val floats = if (floatPcm) buffer.asFloatBuffer() else null
                val shorts = if (floatPcm) null else buffer.asShortBuffer()
                var bin = -1
                var sum = 0.0
                var count = 0L
                var frame = 0
                var i = 0
                while (i + step <= samples) {
                    val timeUs: Long = startUs + frame * 1_000_000L / sampleRate
                    if (timeUs >= countFromUs && timeUs < countUntilUs) {
                        val frameBin: Int = (timeUs / BIN_US).toInt().coerceIn(0, loudness.size - 1)
                        if (frameBin != bin) {
                            if (bin >= 0 && count > 0) loudness.add(bin, sum, count)
                            bin = frameBin
                            sum = 0.0
                            count = 0L
                        }
                        for (c in 0 until step) {
                            val v: Double =
                                if (floats != null) floats.get(i + c).toDouble()
                                else shorts!!.get(i + c) / 32768.0
                            sum += v * v
                        }
                        count += step
                    }
                    i += step
                    frame++
                }
                if (bin >= 0 && count > 0) loudness.add(bin, sum, count)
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
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                            sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        continue
                    }
                    if (out < 0) return false
                    if (info.size > 0) {
                        val buffer: ByteBuffer = codec.getOutputBuffer(out)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        measure(
                            buffer.slice().order(ByteOrder.nativeOrder()),
                            info.presentationTimeUs,
                        )
                    }
                    val ended: Boolean = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(out, false)
                    if (ended) return true
                }
            }

            while (true) {
                if (!scope.isActive) return false
                val time: Long = extractor.sampleTime
                if (time < 0) break
                // Next part's job from here
                if (time >= countUntilUs) break
                val index: Int = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val size: Int = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, 0)
                        break
                    }
                    codec.queueInputBuffer(index, 0, size, time, 0)
                    extractor.advance()
                    if (time - lastReportUs >= PROGRESS_EVERY_US) {
                        lastReportUs = time
                        onProgress()
                    }
                }
                drain()
            }
            // Flush the tail
            var endIndex = -1
            var tries = 0
            while (endIndex < 0 && tries++ < 40) endIndex =
                codec.dequeueInputBuffer(TIMEOUT_US).also { if (it < 0) drain() }
            if (endIndex >= 0)
                codec.queueInputBuffer(endIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            tries = 0
            while (tries++ < 200 && scope.isActive && !drain()) Thread.sleep(5)
            return scope.isActive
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
        private const val BIN_US = 50_000L
        private const val EXTRA_BINS = 600
        // Loud modern masters sit around here, anything at or above it is a full bar
        private const val FULL_SCALE_RMS = 0.45
        private const val PROGRESS_EVERY_US = 15_000_000L
        private const val SEGMENTS = 6
        private const val OVERLAP_US = 500_000L
        private const val QUICK_POINTS = 64
        private const val QUICK_WARMUP_US = 50_000L
        private const val QUICK_LISTEN_US = 150_000L
        private const val QUICK_WAIT_TRIES = 6
        private const val MIN_PART_US = 5_000_000L
        // Under this one reader is enough
        private const val SEGMENT_MIN_US = 40_000_000L
        private val UNSAFE_CHARS = Regex("[^A-Za-z0-9-]")
    }
}
