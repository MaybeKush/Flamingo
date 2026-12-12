/*
 * Copyright (c) 2026 Auxio Project
 * SwipeTouchListener.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.ui

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot
import org.oxycblt.auxio.playback.gesture.SwipeDirection

/**
 * Turns drags on any part of the player into [SwipeDirection]s and reports them while they happen,
 * so whatever the swipe does can follow the finger. Taps and long presses on the view still work, a
 * swipe cancels them.
 *
 * @param consumeDown Whether to take the touch even when the view itself isn't clickable.
 */
class SwipeTouchListener(
    context: Context,
    private val consumeDown: Boolean = false,
    private val handler: Handler,
) : View.OnTouchListener {
    interface Handler {
        /** Whether a downward drag should be kept away from the bottom sheet. */
        val claimsDownDrag: Boolean
            get() = true

        /** Axis is locked. Return true to follow this swipe, false to leave it to everyone else. */
        fun onStart(direction: SwipeDirection): Boolean

        fun onDrag(direction: SwipeDirection, dx: Float, dy: Float) {}

        fun onEnd(
            direction: SwipeDirection,
            dx: Float,
            dy: Float,
            vx: Float,
            vy: Float,
            cancelled: Boolean,
        )
    }

    private enum class State {
        IDLE,
        SWIPING,
        IGNORED,
    }

    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val doubleSlop: Int = ViewConfiguration.get(context).scaledDoubleTapSlop
    private var __downX = 0f
    private var __downY = 0f
    private var __lastX = 0f
    private var __lastY = 0f
    private var __lastTime = 0L
    private var __vx = 0f
    private var __vy = 0f
    private var __state = State.IDLE
    private var __direction = SwipeDirection.LEFT
    private var __tapUpTime = 0L
    private var __tapX = 0f
    private var __tapY = 0f
    private var __doubled = false

    val isSwiping: Boolean
        get() = __state == State.SWIPING

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        // Raw coords, the view itself might be moving along with the drag
        val x: Float = event.rawX
        val y: Float = event.rawY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                __downX = x
                __downY = y
                __lastX = x
                __lastY = y
                __lastTime = SystemClock.uptimeMillis()
                __vx = 0f
                __vy = 0f
                // Second tap of a double tap, dragging on it does nothing
                __doubled =
                    event.eventTime - __tapUpTime <= ViewConfiguration.getDoubleTapTimeout() &&
                        hypot(x - __tapX, y - __tapY) <= doubleSlop
                __state = if (__doubled) State.IGNORED else State.IDLE
                // Coz the sheet would steal the drag otherwise
                if (handler.claimsDownDrag) view.parent?.requestDisallowInterceptTouchEvent(true)
                return consumeDown
            }
            MotionEvent.ACTION_MOVE -> {
                if (__state == State.IGNORED) return false
                trackVelocity(x, y)
                val dx: Float = x - __downX
                val dy: Float = y - __downY
                if (__state == State.IDLE) {
                    if (abs(dx) < slop && abs(dy) < slop) return false
                    __direction =
                        if (abs(dx) > abs(dy)) {
                            if (dx < 0) SwipeDirection.LEFT else SwipeDirection.RIGHT
                        } else {
                            if (dy < 0) SwipeDirection.UP else SwipeDirection.DOWN
                        }
                    if (!handler.onStart(__direction)) {
                        __state = State.IGNORED
                        return false
                    }
                    __state = State.SWIPING
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    view.cancelLongPress()
                    view.isPressed = false
                }
                handler.onDrag(__direction, dx, dy)
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (__state != State.SWIPING) {
                    __state = State.IDLE
                    val still: Boolean = abs(x - __downX) < slop && abs(y - __downY) < slop
                    val quick: Boolean =
                        event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
                    __tapUpTime = if (still && quick && !__doubled) event.eventTime else 0L
                    __tapX = __downX
                    __tapY = __downY
                    return false
                }
                trackVelocity(x, y)
                __state = State.IDLE
                handler.onEnd(__direction, x - __downX, y - __downY, __vx, __vy, false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (__state == State.SWIPING)
                    handler.onEnd(__direction, x - __downX, y - __downY, 0f, 0f, true)
                __state = State.IDLE
            }
        }
        return false
    }

    // Smoothed px/s, good enough to tell a fling from a slow drag
    private fun trackVelocity(x: Float, y: Float) {
        val now: Long = SystemClock.uptimeMillis()
        val elapsed: Long = now - __lastTime
        if (elapsed <= 0) return
        __vx = __vx * 0.4f + ((x - __lastX) * 1000f / elapsed) * 0.6f
        __vy = __vy * 0.4f + ((y - __lastY) * 1000f / elapsed) * 0.6f
        __lastX = x
        __lastY = y
        __lastTime = now
    }
}
