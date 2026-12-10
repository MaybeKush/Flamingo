/*
 * Copyright (c) 2026 Auxio Project
 * LoudnessRepository.kt is part of Auxio.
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

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.fs.Format
import org.oxycblt.musikr.metadata.TagWriter
import timber.log.Timber as L

/**
 * Measured volumes of songs. They're kept here until written into the file itself as ReplayGain
 * tags.
 */
@Singleton
class LoudnessRepository @Inject constructor(@ApplicationContext private val context: Context) {
    // Not in cacheDir, android clearing that would redo the whole library
    private val __gains: SharedPreferences =
        context.getSharedPreferences("normalizer", Context.MODE_PRIVATE)
    // Written ones, only held until the library has read the new tag
    private val __written: SharedPreferences =
        context.getSharedPreferences("normalizer_written", Context.MODE_PRIVATE)
    // Measured by hand, these win over the file's own tags
    private val __forced: SharedPreferences =
        context.getSharedPreferences("normalizer_forced", Context.MODE_PRIVATE)
    // Not filesDir, the data folder would copy a whole song out of it
    private val __backup = File(context.noBackupFilesDir, "normalize_backup")
    private val __backupOwner = File(context.noBackupFilesDir, "normalize_backup_uri")
    private val __fileLock = Any()
    private val __autoScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val __autoLock = Mutex()
    // Songs already tried on their own, so a broken one isn't decoded on every play
    private val __asked = HashSet<String>()

    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    private val _forces = MutableStateFlow(0)
    val forces: StateFlow<Int> = _forces

    init {
        // In case the app died in the middle of writing a file
        CoroutineScope(Dispatchers.IO).launch { synchronized(__fileLock) { restoreBackup() } }
    }

    /** Measured, and not written into the file yet. */
    fun isNormalized(song: Song): Boolean =
        (song.replayGainAdjustment.track == null || isForced(song)) && __gains.contains(keyOf(song))

    fun isForced(song: Song): Boolean = __forced.contains(keyOf(song))

    fun needsAnalysis(song: Song): Boolean =
        song.replayGainAdjustment.track == null &&
            !__gains.contains(keyOf(song)) &&
            !__written.contains(keyOf(song))

    /** The track gain to play [song] with, null to go by the file's own tags. */
    fun gainFor(song: Song): Float? {
        val key: String = keyOf(song)
        if (__forced.contains(key)) return __gains.getFloat(key, 0f)
        if (song.replayGainAdjustment.track != null) {
            if (__written.contains(key)) __written.edit { remove(key) }
            return null
        }
        if (__gains.contains(key)) return __gains.getFloat(key, 0f)
        if (__written.contains(key)) return __written.getFloat(key, 0f)
        return null
    }

    /**
     * Measures [song] in the background if it has no volume yet, so a song nobody ran "Normalize
     * all" on still plays normalized. It takes over once the measuring is done.
     */
    fun measureSoon(song: Song) {
        if (!needsAnalysis(song)) return
        synchronized(__asked) { if (!__asked.add(keyOf(song))) return }
        __autoScope.launch { __autoLock.withLock { analyze(song) } }
    }

    /** Drops whatever [measureSoon] still has going. */
    fun stopMeasuring() {
        __autoScope.coroutineContext.cancelChildren()
        synchronized(__asked) { __asked.clear() }
    }

    fun clearMeasured() {
        stopMeasuring()
        __forced.edit { clear() }
        __gains.edit { clear() }
        _changes.update { it + 1 }
    }

    /** False if the file can't be decoded. */
    suspend fun analyze(song: Song, force: Boolean = false): Boolean {
        val gain: Float = measure(song) ?: return false
        // Paused or reset right as it finished
        currentCoroutineContext().ensureActive()
        __gains.edit { putFloat(keyOf(song), gain) }
        if (force) {
            __forced.edit { putBoolean(keyOf(song), true) }
            _forces.update { it + 1 }
        }
        _changes.update { it + 1 }
        return true
    }

    /**
     * Tags the file in place. A copy is held while writing, in case something goes wrong halfway.
     * False if the file couldn't be written.
     */
    fun write(song: Song): Boolean {
        // The library couldn't read a tag back from these anyway
        if (song.format is Format.Unknown) return false
        val key: String = keyOf(song)
        synchronized(__fileLock) {
            if (!restoreBackup() || !__gains.contains(key)) return false
            // A tag of exactly 0 reads back as no tag
            val measured: Float = __gains.getFloat(key, 0f)
            val gain: Float = if (abs(measured) < 0.01f) 0.01f else measured
            try {
                val file: ParcelFileDescriptor =
                    context.contentResolver.openFileDescriptor(song.uri, "rw") ?: return false
                val ok: Boolean = file.use {
                    context.contentResolver.openInputStream(song.uri)!!.use { input ->
                        __backup.outputStream().use { input.copyTo(it) }
                    }
                    __backupOwner.writeText(song.uri.toString())
                    TagWriter.write(it.detachFd(), tagsFor(song, gain))
                }
                if (!ok) {
                    restoreBackup()
                    return false
                }
            } catch (e: Exception) {
                L.e("Unable to write volume: $e")
                restoreBackup()
                return false
            }
            __backupOwner.delete()
            __backup.delete()
            __written.edit { putFloat(key, gain) }
            __forced.edit { remove(key) }
            __gains.edit { remove(key) }
        }
        _changes.update { it + 1 }
        return true
    }

    private fun keyOf(song: Song): String = song.uid.toString()

    private fun tagsFor(song: Song, gain: Float): Map<String, String> {
        val format: Format = song.format
        val opus: Boolean =
            format == Format.Opus || (format as? Format.Ogg)?.containing == Format.Opus
        // Opus has its own tag, in 1/256 dB and 5 dB under the ReplayGain scale
        val tags = LinkedHashMap<String, String>()
        if (opus) tags["R128_TRACK_GAIN"] = ((gain - 5f) * 256).roundToInt().toString()
        else tags["REPLAYGAIN_TRACK_GAIN"] = String.format(Locale.US, "%.2f dB", gain)
        // Measured over the file's own tags, so its old album volume has to go too
        if (isForced(song)) {
            tags["R128_ALBUM_GAIN"] = ""
            tags["REPLAYGAIN_ALBUM_GAIN"] = ""
        }
        return tags
    }

    // Puts back a file that a write left half done. False if it still can't
    private fun restoreBackup(): Boolean {
        // No owner means the copy never finished, so the song was never touched
        if (!__backupOwner.exists()) {
            __backup.delete()
            return true
        }
        try {
            val uri: Uri = Uri.parse(__backupOwner.readText())
            // A refused write usually changes nothing, no point rewriting the song then
            if (!matchesBackup(uri)) {
                context.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
                    __backup.inputStream().use { it.copyTo(output) }
                }
            }
        } catch (e: FileNotFoundException) {
            L.w("Song of the backup is gone: $e")
        } catch (e: Exception) {
            L.e("Unable to restore a song: $e")
            return false
        }
        __backupOwner.delete()
        __backup.delete()
        return true
    }

    private fun matchesBackup(uri: Uri): Boolean =
        context.contentResolver.openInputStream(uri)!!.buffered().use { now ->
            __backup.inputStream().buffered().use { before ->
                var byte: Int
                var same: Boolean
                do {
                    byte = now.read()
                    same = byte == before.read()
                } while (same && byte >= 0)
                same
            }
        }

    // Decodes the whole song, null if it breaks along the way
    private suspend fun measure(song: Song): Float? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, song.uri, null)
            val track: Int =
                (0 until extractor.trackCount).firstOrNull {
                    val mime: String? = extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    mime?.startsWith("audio/") == true
                } ?: return null
            val format: MediaFormat = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val decoder: MediaCodec =
                MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var meter: LoudnessMeter? = null
            var floatPcm = false
            var inputDone = false
            var idle = 0
            while (idle < MAX_IDLE) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val index: Int = decoder.dequeueInputBuffer(0)
                    if (index >= 0) {
                        val size: Int = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                index,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        idle = 0
                    }
                }
                val out: Int = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                if (out < 0) {
                    idle++
                    continue
                }
                idle = 0
                if (info.size > 0) {
                    val active: LoudnessMeter =
                        meter
                            ?: decoder.outputFormat.let { output ->
                                floatPcm =
                                    output.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                        output.getInteger(MediaFormat.KEY_PCM_ENCODING) ==
                                            AudioFormat.ENCODING_PCM_FLOAT
                                LoudnessMeter(
                                        output.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                                        output.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                                    )
                                    .also { meter = it }
                            }
                    val buffer: ByteBuffer = decoder.getOutputBuffer(out)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    active.add(buffer.slice().order(ByteOrder.nativeOrder()), floatPcm)
                }
                decoder.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return meter?.gain()
            }
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.w("Unable to measure a song: $e")
            return null
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (e: Exception) {}
            extractor.release()
        }
    }

    private companion object {
        const val TIMEOUT_US = 5000L
        // About 3 seconds of the decoder giving nothing back
        const val MAX_IDLE = 600
    }
}
