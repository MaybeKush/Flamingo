/*
 * Copyright (c) 2026 Auxio Project
 * PinchZoomListener.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list.recycler

import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.recyclerview.widget.RecyclerView

/** Turns a two finger pinch on a list into zoom steps (+1 zoom in, -1 zoom out). */
class PinchZoomListener(context: Context, private val onStep: (Int) -> Unit) :
    RecyclerView.OnItemTouchListener {
    private var __factor = 1f
    private var __recycler: RecyclerView? = null
    private val detector =
        ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    __factor = 1f
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    __factor *= detector.scaleFactor
                    if (__factor > STEP_IN) {
                        __factor = 1f
                        onStep(1)
                        pulse()
                    } else if (__factor < STEP_OUT) {
                        __factor = 1f
                        onStep(-1)
                        pulse()
                    }
                    return true
                }
            },
        )

    // New size settles in instead of snapping
    private fun pulse() {
        val rv: RecyclerView = __recycler ?: return
        rv.animate().cancel()
        rv.alpha = 0.3f
        rv.scaleX = 0.94f
        rv.scaleY = 0.94f
        rv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).start()
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        __recycler = rv
        detector.onTouchEvent(e)
        if (e.pointerCount > 1) rv.parent?.requestDisallowInterceptTouchEvent(true)
        return detector.isInProgress
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        __recycler = rv
        detector.onTouchEvent(e)
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    private companion object {
        const val STEP_IN = 1.3f
        const val STEP_OUT = 0.77f
    }
}
