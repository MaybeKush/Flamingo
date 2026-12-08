/*
 * Copyright (c) 2026 Auxio Project
 * SleepTimer.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.oxycblt.auxio.playback.state.PlaybackStateManager

/** Pauses playback after a set time. Lives as long as the app process does. */
@Singleton
class SleepTimer @Inject constructor(private val playbackManager: PlaybackStateManager) {
    private val handler = Handler(Looper.getMainLooper())
    private var __endAtMs = 0L
    private var __finishSong = false
    // Queue spot that gets to play out after time is up
    private var __lastIndex: Int? = null

    /** Millis left until playback pauses, 0 while the last song plays out, null if off. */
    val remainingMs: StateFlow<Long?>
        field = MutableStateFlow<Long?>(null)

    private val tick =
        object : Runnable {
            override fun run() {
                val left = __endAtMs - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    if (__finishSong) playOut() else stop()
                    return
                }
                remainingMs.value = left
                handler.postDelayed(this, 1000)
            }

            private fun playOut() {
                val last: Int = __lastIndex ?: playbackManager.index
                __lastIndex = last
                val song = playbackManager.currentSong
                if (song == null || !playbackManager.progression.isPlaying) {
                    stop()
                    return
                }
                val progression = playbackManager.progression
                // In real time, which speed stretches or squeezes
                val songLeft: Long =
                    ((song.durationMs - progression.calculateElapsedPositionMs()) /
                            progression.speed)
                        .toLong()
                // Stops a hair early so the next one never starts
                if (playbackManager.index != last || songLeft <= END_MARGIN_MS) {
                    stop()
                    return
                }
                remainingMs.value = 0L
                handler.postDelayed(this, (songLeft - END_MARGIN_MS).coerceIn(50L, 500L))
            }
        }

    fun start(minutes: Int, finishSong: Boolean) {
        handler.removeCallbacks(tick)
        __finishSong = finishSong
        __lastIndex = null
        __endAtMs = SystemClock.elapsedRealtime() + minutes * 60_000L
        tick.run()
    }

    fun cancel() {
        handler.removeCallbacks(tick)
        remainingMs.value = null
    }

    private fun stop() {
        remainingMs.value = null
        playbackManager.playing(false)
    }

    private companion object {
        const val END_MARGIN_MS = 250L
    }
}
