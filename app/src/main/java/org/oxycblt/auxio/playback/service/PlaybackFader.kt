/*
 * Copyright (c) 2026 Auxio Project
 * PlaybackFader.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.service

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Player
import org.oxycblt.auxio.playback.PlaybackSettings

/** The one place that sets the player volume, so fades and ducking don't undo each other. */
class PlaybackFader(
    private val player: Player,
    private val playbackSettings: PlaybackSettings,
) : Player.Listener {
    var duck: Float = 1f
        set(value) {
            field = value
            applyVolume()
        }

    /** A pause is on its way, the player is still playing until the fade ends. */
    val pausing: Boolean
        get() = __afterFade != null

    private val __handler = Handler(player.applicationLooper)
    private var __level = 1f
    private var __from = 0f
    private var __to = 1f
    private var __startedAt = 0L
    private var __durationMs = 1L
    private var __ramping = false
    private var __afterFade: (() -> Unit)? = null

    // Not a ValueAnimator, those stop working when animations are turned off
    private val __step =
        object : Runnable {
            override fun run() {
                val done: Float =
                    ((SystemClock.uptimeMillis() - __startedAt) / __durationMs.toFloat()).coerceIn(
                        0f,
                        1f,
                    )
                __level = __from + (__to - __from) * done
                applyVolume()
                if (done < 1f) {
                    __handler.postDelayed(this, STEP_MS)
                    return
                }
                __ramping = false
                val after: (() -> Unit)? = __afterFade
                __afterFade = null
                after?.invoke()
            }
        }

    fun attach() {
        player.addListener(this)
    }

    fun release() {
        cancel()
        player.removeListener(this)
    }

    /** Up from silence, after a skip or seek. */
    fun fadeIn() {
        cancel()
        setLevel(0f)
        ramp(1f, IN_MS)
    }

    /** Back up from wherever it got to, for a pause that was called off. */
    fun resume() {
        cancel()
        ramp(1f, IN_MS)
    }

    fun fadeOut(then: () -> Unit) {
        cancel()
        __afterFade = then
        ramp(0f, OUT_MS)
    }

    fun cancel() {
        __handler.removeCallbacks(__step)
        __ramping = false
        __afterFade = null
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) {
            // The volume is left where it is, the next play brings it back
            cancel()
            return
        }
        if (__ramping) return
        if (playbackSettings.fadePlay) fadeIn() else setLevel(1f)
    }

    private fun ramp(to: Float, durationMs: Long) {
        __from = __level
        __to = to
        __durationMs = durationMs
        __startedAt = SystemClock.uptimeMillis()
        __ramping = true
        __handler.post(__step)
    }

    private fun setLevel(level: Float) {
        __level = level
        applyVolume()
    }

    private fun applyVolume() {
        player.volume = duck * __level
    }

    private companion object {
        const val IN_MS = 250L
        const val OUT_MS = 200L
        const val STEP_MS = 15L
    }
}
