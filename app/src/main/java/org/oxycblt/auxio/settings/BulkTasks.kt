/*
 * Copyright (c) 2026 Auxio Project
 * BulkTasks.kt is part of Auxio.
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
 
package org.oxycblt.auxio.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.playback.lyrics.LyricsBusyException
import org.oxycblt.auxio.playback.lyrics.LyricsIndex
import org.oxycblt.auxio.playback.lyrics.LyricsRepository
import org.oxycblt.auxio.playback.normalize.LoudnessRepository
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.waveform.WaveformRepository
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/** Jobs over the whole library. They keep going after Settings is left. */
@Singleton
class BulkTasks
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val lyricsRepository: LyricsRepository,
    private val lyricsIndex: LyricsIndex,
    private val waveformRepository: WaveformRepository,
    private val loudnessRepository: LoudnessRepository,
    private val playbackManager: PlaybackStateManager,
) {
    enum class State {
        RUNNING,
        DONE,
        CANCELLED,
        /** Gave up, the server wouldn't answer. */
        UNREACHABLE,
    }

    /** [done] of [total] songs looked at, [made] of those got something new. */
    data class Progress(val state: State, val done: Int, val total: Int, val made: Int)

    private val __scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var __lyricsJob: Job? = null
    private var __waveformJob: Job? = null
    private var __loudnessJob: Job? = null
    private var __writeJob: Job? = null
    // The waveform and loudness jobs take turns, both decode whole songs
    private val __decoding = Mutex()
    // Progress is kept here so an update doesn't lose it
    private val __prefs: SharedPreferences =
        context.getSharedPreferences("flamingo_bulk_tasks", Context.MODE_PRIVATE)

    private val _lyrics = MutableStateFlow(restored(LYRICS))
    val lyrics: StateFlow<Progress?> = _lyrics

    private val _waveforms = MutableStateFlow(restored(WAVEFORMS))
    val waveforms: StateFlow<Progress?> = _waveforms

    private val _loudness = MutableStateFlow(restored(LOUDNESS))
    val loudness: StateFlow<Progress?> = _loudness

    private val _writing = MutableStateFlow(restored(WRITING))
    val writing: StateFlow<Progress?> = _writing

    init {
        keep(LYRICS, _lyrics)
        keep(WAVEFORMS, _waveforms)
        keep(LOUDNESS, _loudness)
        keep(WRITING, _writing)
    }

    /** Looks online for every song without lyrics. False if the library isn't loaded yet. */
    fun findLyrics(): Boolean {
        if (__lyricsJob?.isActive == true) return true
        val songs: List<Song> = musicRepository.library?.songs?.toList() ?: return false
        _lyrics.value = Progress(State.RUNNING, 0, songs.size, 0)
        __lyricsJob = __scope.launch {
            var made = 0
            var failures = 0
            var index = 0
            try {
                while (index < songs.size) {
                    ensureActive()
                    val song: Song = songs[index]
                    var asked = false
                    // The cheap checks go first, opening the file for every song is the slow part
                    var known: Boolean =
                        lyricsIndex.hasText(song) || lyricsRepository.recentlyMissed(song)
                    if (!known) {
                        // One read, kept in the index so the next run won't open the file again
                        lyricsIndex.reread(song)
                        known = lyricsIndex.hasText(song) || lyricsRepository.isCleared(song)
                    }
                    if (!known) {
                        asked = true
                        try {
                            if (lyricsRepository.fetchQuietly(song)) {
                                lyricsIndex.reread(song)
                                made++
                            }
                            failures = 0
                        } catch (e: IOException) {
                            L.w("Lyrics request failed: $e")
                            if (++failures >= MAX_FAILURES) {
                                _lyrics.value = Progress(State.UNREACHABLE, index, songs.size, made)
                                return@launch
                            }
                            // Waits longer each time, or as long as the server asks, then retries
                            val asks: Long = (e as? LyricsBusyException)?.retryAfterMs ?: 0
                            delay(maxOf(asks, BACKOFF_MS shl (failures - 1)))
                            continue
                        }
                    }
                    index++
                    report(_lyrics, index, made)
                    // Only songs that went online need spacing out
                    if (asked) delay(LYRICS_GAP_MS)
                }
                _lyrics.value = Progress(State.DONE, index, songs.size, made)
            } finally {
                lyricsIndex.flush()
            }
        }
        return true
    }

    /** Draws the seekbar waveform of every song that hasn't got one. */
    fun makeWaveforms(): Boolean {
        if (__waveformJob?.isActive == true) return true
        val library: List<Song> = musicRepository.library?.songs?.toList() ?: return false
        _waveforms.value = Progress(State.RUNNING, 0, library.size, 0)
        __waveformJob = __scope.launch {
            val songs: List<Song> = library.filterNot(waveformRepository::isCached)
            _waveforms.update {
                if (it?.state == State.RUNNING) it.copy(total = songs.size) else it
            }
            var made = 0
            var index = 0
            while (index < songs.size) {
                ensureActive()
                val result: Boolean? = __decoding.withLock {
                    waveformRepository.cacheInBackground(songs[index])
                }
                // The song on screen needed the decoder, try this one again shortly
                if (result == null) {
                    delay(INTERRUPTED_MS)
                    continue
                }
                if (result) made++
                index++
                report(_waveforms, index, made)
                // Breathing room, decoding flat out heats the phone
                delay(WAVEFORM_GAP_MS)
            }
            _waveforms.value = Progress(State.DONE, index, songs.size, made)
        }
        return true
    }

    /** Measures every song that has no volume yet, pausing just stops it. */
    fun normalizeAll(): Boolean {
        if (__loudnessJob?.isActive == true) return true
        val library: List<Song> = musicRepository.library?.songs?.toList() ?: return false
        _loudness.value = Progress(State.RUNNING, 0, 0, 0)
        __loudnessJob = __scope.launch {
            // Shuffled, the ones that can't be measured would all pile up at the front otherwise
            val songs: List<Song> = library.filter(loudnessRepository::needsAnalysis).shuffled()
            _loudness.update {
                if (it?.state == State.RUNNING) it.copy(total = songs.size) else it
            }
            var made = 0
            for ((index, song) in songs.withIndex()) {
                ensureActive()
                if (__decoding.withLock { loudnessRepository.analyze(song) }) made++
                ensureActive()
                report(_loudness, index + 1, made)
                delay(WAVEFORM_GAP_MS)
            }
            _loudness.value = Progress(State.DONE, songs.size, songs.size, made)
        }
        return true
    }

    /** Measures one [song] again, even if its file already has a volume. */
    fun forceNormalize(song: Song, onDone: (Boolean) -> Unit) {
        __scope.launch {
            val ok: Boolean = __decoding.withLock { loudnessRepository.analyze(song, true) }
            withContext(Dispatchers.Main) { onDone(ok) }
        }
    }

    /** Writes every measured volume into its song file. */
    fun writeVolumes(): Boolean {
        if (__writeJob?.isActive == true) return true
        val library: List<Song> = musicRepository.library?.songs?.toList() ?: return false
        _writing.value = Progress(State.RUNNING, 0, 0, 0)
        __writeJob = __scope.launch {
            val songs: List<Song> = library.filter(loudnessRepository::isNormalized)
            _writing.update {
                if (it?.state == State.RUNNING) it.copy(total = songs.size) else it
            }
            var made = 0
            try {
                for ((index, song) in songs.withIndex()) {
                    ensureActive()
                    if (!inPlayer(song) && loudnessRepository.write(song)) made++
                    ensureActive()
                    report(_writing, index + 1, made)
                }
                _writing.value = Progress(State.DONE, songs.size, songs.size, made)
            } finally {
                // One reload at the end picks up all the new tags
                if (made > 0) musicRepository.requestIndex(true)
            }
        }
        return true
    }

    // Playing now or buffered next, rewriting it under the player would glitch
    private fun inPlayer(song: Song): Boolean =
        playbackManager.currentSong?.uid == song.uid ||
            playbackManager.queue.getOrNull(playbackManager.index + 1)?.uid == song.uid

    fun pauseNormalize() = cancel(__loudnessJob, _loudness)

    fun pauseWrite() = cancel(__writeJob, _writing)

    // So the dialog doesn't offer to continue something that was reset
    fun forgetNormalize() {
        _loudness.value = null
        _writing.value = null
    }

    fun cancelLyrics() = cancel(__lyricsJob, _lyrics)

    fun cancelWaveforms() = cancel(__waveformJob, _waveforms)

    private fun cancel(job: Job?, progress: MutableStateFlow<Progress?>) {
        job?.cancel()
        progress.update {
            if (it?.state == State.RUNNING) it.copy(state = State.CANCELLED) else it
        }
    }

    // Never brings a cancelled job back to running
    private fun report(progress: MutableStateFlow<Progress?>, done: Int, made: Int) {
        progress.update {
            if (it?.state == State.RUNNING) it.copy(done = done, made = made) else it
        }
    }

    // Saves every change, quick ones fold into the latest
    private fun keep(key: String, progress: StateFlow<Progress?>) {
        __scope.launch {
            progress.collect { value: Progress? ->
                __prefs.edit {
                    if (value == null) remove(key)
                    else
                        putString(
                            key,
                            "${value.state.name} ${value.done} ${value.total} ${value.made}",
                        )
                }
                delay(KEEP_GAP_MS)
            }
        }
    }

    private fun restored(key: String): Progress? {
        val parts: List<String> = __prefs.getString(key, null)?.split(' ') ?: return null
        if (parts.size != 4) return null
        val state: State = runCatching { State.valueOf(parts[0]) }.getOrNull() ?: return null
        val numbers: List<Int> = parts.drop(1).map { it.toIntOrNull() ?: return null }
        // Cut off by the app dying or updating, it can be picked up where it was
        val shown: State = if (state == State.RUNNING) State.CANCELLED else state
        return Progress(shown, numbers[0], numbers[1], numbers[2])
    }

    private companion object {
        const val LYRICS = "lyrics"
        const val WAVEFORMS = "waveforms"
        const val LOUDNESS = "loudness"
        const val WRITING = "writing"
        const val KEEP_GAP_MS = 1000L
        const val LYRICS_GAP_MS = 1000L
        const val WAVEFORM_GAP_MS = 300L
        const val INTERRUPTED_MS = 3000L
        const val BACKOFF_MS = 5000L
        const val MAX_FAILURES = 5
    }
}
