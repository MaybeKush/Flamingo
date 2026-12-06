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

    /** Millis left until playback pauses, null if no timer is running. */
    val remainingMs: StateFlow<Long?>
        field = MutableStateFlow<Long?>(null)

    private val tick =
        object : Runnable {
            override fun run() {
                val left = __endAtMs - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    remainingMs.value = null
                    playbackManager.playing(false)
                    return
                }
                remainingMs.value = left
                handler.postDelayed(this, 1000)
            }
        }

    fun start(minutes: Int) {
        handler.removeCallbacks(tick)
        __endAtMs = SystemClock.elapsedRealtime() + minutes * 60_000L
        tick.run()
    }

    fun cancel() {
        handler.removeCallbacks(tick)
        remainingMs.value = null
    }
}
