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
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max
import org.oxycblt.auxio.playback.gesture.SwipeDirection

/**
 * Turns swipes on any part of the player into [SwipeDirection]s, same as the cover does. Taps and
 * long presses on the view still work, a swipe cancels them.
 *
 * @param consumeDown Whether to take the touch even when the view itself isn't clickable.
 */
class SwipeTouchListener(
    context: Context,
    private val consumeDown: Boolean = false,
    private val onSwipe: (SwipeDirection) -> Unit,
) : View.OnTouchListener {
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private var __downX = 0f
    private var __downY = 0f
    private var __swiping = false

    override fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                __downX = event.x
                __downY = event.y
                __swiping = false
                // Coz the sheet would steal every drag started here
                view.parent?.requestDisallowInterceptTouchEvent(true)
                return consumeDown
            }
            MotionEvent.ACTION_MOVE -> {
                if (!__swiping && distance(event) > slop * 2) {
                    __swiping = true
                    view.cancelLongPress()
                    view.isPressed = false
                }
                return __swiping
            }
            MotionEvent.ACTION_UP -> {
                if (!__swiping) return false
                __swiping = false
                val dx: Float = event.x - __downX
                val dy: Float = event.y - __downY
                if (distance(event) > slop * 6)
                    onSwipe(
                        if (abs(dx) > abs(dy)) {
                            if (dx < 0) SwipeDirection.LEFT else SwipeDirection.RIGHT
                        } else {
                            if (dy < 0) SwipeDirection.UP else SwipeDirection.DOWN
                        },
                    )
                return true
            }
            MotionEvent.ACTION_CANCEL -> __swiping = false
        }
        return false
    }

    private fun distance(event: MotionEvent): Float =
        max(abs(event.x - __downX), abs(event.y - __downY))
}
