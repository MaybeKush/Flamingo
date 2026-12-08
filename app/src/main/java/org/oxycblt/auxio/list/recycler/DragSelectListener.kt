/*
 * Copyright (c) 2026 Auxio Project
 * DragSelectListener.kt is part of Auxio.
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

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import org.oxycblt.auxio.R

/** The one [DragSelectListener] of this list, added if it isn't there yet. */
fun RecyclerView.dragSelect(): DragSelectListener =
    getTag(R.id.tag_drag_select) as? DragSelectListener
        ?: DragSelectListener(this).also {
            setTag(R.id.tag_drag_select, it)
            addOnItemTouchListener(it)
        }

/** Carries a hold on into a drag, reporting whichever row the finger reaches. */
class DragSelectListener(private val recycler: RecyclerView) : RecyclerView.OnItemTouchListener {
    private val slop: Int = ViewConfiguration.get(recycler.context).scaledTouchSlop
    private val edge: Float = 72 * recycler.resources.displayMetrics.density
    private val speed: Float = 16 * recycler.resources.displayMetrics.density
    private var __onRow: ((View) -> Unit)? = null
    private var __cover: View? = null
    private var __seen = false
    private var __moved = false
    private var __scrolling = false
    private var __startX = 0f
    private var __startY = 0f
    private var __x = 0f
    private var __y = 0f
    private val __scroll =
        object : Runnable {
            override fun run() {
                val by: Int = if (__onRow == null) 0 else pull()
                if (by == 0 || !recycler.canScrollVertically(by)) {
                    __scrolling = false
                    return
                }
                recycler.scrollBy(0, by)
                pick()
                recycler.postOnAnimation(this)
            }
        }

    /**
     * Call from a long click, the touch that's still down becomes the drag.
     *
     * @param cover Whatever floats over the bottom of the list.
     */
    fun start(cover: View?, onRow: (View) -> Unit) {
        stop()
        __onRow = onRow
        __cover = cover
        // No tab swipes or sheet drags until the finger lifts
        recycler.parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (__onRow == null) return false
        when (e.actionMasked) {
            // Taken right away so the list doesn't scroll off with it
            MotionEvent.ACTION_MOVE -> {
                track(e)
                return true
            }
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> stop()
        }
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (__onRow != null) track(e)
            MotionEvent.ACTION_POINTER_UP -> if (e.actionIndex == 0) stop()
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> stop()
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    private fun stop() {
        __onRow = null
        __cover = null
        __seen = false
        __moved = false
        __scrolling = false
        recycler.removeCallbacks(__scroll)
    }

    private fun track(e: MotionEvent) {
        __x = e.x
        __y = e.y
        if (!__seen) {
            __seen = true
            __startX = e.x
            __startY = e.y
        }
        // Rows can shift under a still finger when the selection bars show up
        if (!__moved && abs(__x - __startX) < slop && abs(__y - __startY) < slop) return
        __moved = true
        pick()
        if (!__scrolling && pull() != 0) {
            __scrolling = true
            recycler.postOnAnimation(__scroll)
        }
    }

    private fun pick() {
        val area: Rect = area()
        if (area.height() <= 0) return
        val x: Float = __x.coerceIn(0f, recycler.width - 1f)
        val y: Float = __y.coerceIn(area.top.toFloat(), area.bottom - 1f)
        val row: View = recycler.findChildViewUnder(x, y) ?: return
        __onRow?.invoke(row)
    }

    // How far to scroll this frame, only towards the edge the finger was dragged to
    private fun pull(): Int {
        val area: Rect = area()
        val up: Float = (area.top + edge - __y) / edge
        if (up > 0 && __y < __startY - slop) return -ceil(speed * min(up, 1f)).toInt()
        val down: Float = (__y - (area.bottom - edge)) / edge
        if (down > 0 && __y > __startY + slop) return ceil(speed * min(down, 1f)).toInt()
        return 0
    }

    // The part of the list that's actually in view
    private fun area(): Rect {
        val area = Rect()
        recycler.getLocalVisibleRect(area)
        val cover: View = __cover ?: return area
        if (!cover.isShown || cover.alpha < 0.5f) return area
        val coverAt = IntArray(2)
        val listAt = IntArray(2)
        cover.getLocationInWindow(coverAt)
        recycler.getLocationInWindow(listAt)
        // It can pop up right over the held row
        area.bottom = min(area.bottom, max(coverAt[1] - listAt[1], __startY.toInt() + 1))
        return area
    }
}
