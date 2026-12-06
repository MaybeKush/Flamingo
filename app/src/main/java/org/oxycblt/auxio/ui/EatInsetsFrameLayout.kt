/*
 * Copyright (c) 2025 Auxio Project
 * EatInsetsFrameLayout.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.annotation.AttrRes
import kotlin.math.abs

/**
 * A [FrameLayout] that works around the pre-Android 10 behavior of propagating mutated insets to
 * sibling views. Wrap this around views that to isolate mutated window insets.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class EatInsetsFrameLayout
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, @AttrRes defStyleAttr: Int = 0) :
    FrameLayout(context, attrs, defStyleAttr) {
    /** Called with 1 for a swipe to the left and -1 for a swipe to the right, null disables it. */
    var onPageSwipe: ((Int) -> Unit)? = null
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private var __downX = 0f
    private var __downY = 0f
    private var __tracking = false

    init {
        clipToPadding = false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val callback: (Int) -> Unit = onPageSwipe ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                __downX = ev.x
                __downY = ev.y
                __tracking = true
            }
            // Pinching is for zoom
            MotionEvent.ACTION_POINTER_DOWN -> __tracking = false
            MotionEvent.ACTION_MOVE ->
                if (__tracking) {
                    val dx: Float = ev.x - __downX
                    val dy: Float = ev.y - __downY
                    if (abs(dx) > slop * 4 && abs(dx) > abs(dy) * 2) {
                        __tracking = false
                        callback(if (dx < 0) 1 else -1)
                        return true
                    }
                }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> __tracking = false
        }
        return false
    }

    // Swallow the rest of a swipe we took over
    override fun onTouchEvent(event: MotionEvent): Boolean = onPageSwipe != null

    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        super.dispatchApplyWindowInsets(insets)
        return insets
    }
}
