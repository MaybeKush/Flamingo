/*
 * Copyright (c) 2026 Auxio Project
 * DragSelect.kt is part of Auxio.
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

import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.max
import kotlin.math.min
import org.oxycblt.auxio.R

/**
 * Keeps selecting while the finger is still down after a long press. Anything the finger passes
 * over gets selected (items run the [R.id.tag_drag_select] runnable they were bound with). Scrolls
 * when the finger sits near the top or bottom edge.
 */
class DragSelectListener(private val recycler: RecyclerView) : RecyclerView.OnItemTouchListener {
    private val dp = recycler.resources.displayMetrics.density
    private var active = false
    private var last = RecyclerView.NO_POSITION
    private var x = 0f
    private var y = 0f
    private val autoScroll =
        object : Runnable {
            override fun run() {
                if (!active) return
                val edge = 72 * dp
                val step = (12 * dp).toInt()
                val dy =
                    when {
                        y < edge -> -step
                        y > recycler.height - edge -> step
                        else -> 0
                    }
                if (dy != 0 && recycler.canScrollVertically(dy)) {
                    recycler.scrollBy(0, dy)
                    pick()
                }
                recycler.postOnAnimation(this)
            }
        }

    fun begin(position: Int) {
        active = true
        last = position
        recycler.postOnAnimation(autoScroll)
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (!active) return false
        return when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                track(e)
                true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                active = false
                false
            }
            else -> false
        }
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> track(e)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> active = false
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    private fun track(e: MotionEvent) {
        x = e.x
        y = e.y
        pick()
    }

    private fun pick() {
        val child: View = recycler.findChildViewUnder(x, y) ?: return
        val position = recycler.getChildAdapterPosition(child)
        if (position == RecyclerView.NO_POSITION || position == last) return
        val from = min(last, position)
        val to = max(last, position)
        // Walk every item between the last and the new one so quick drags don't skip rows
        val order = if (position > last) (from + 1)..to else (to - 1) downTo from
        for (p in order) {
            val tag =
                recycler.findViewHolderForAdapterPosition(p)?.itemView?.getTag(R.id.tag_drag_select)
            (tag as? Runnable)?.run()
        }
        last = position
    }
}

/** Starts drag selecting from [position]. The listener is attached the first time it's needed. */
fun RecyclerView.beginDragSelect(position: Int) {
    if (position == RecyclerView.NO_POSITION) return
    val listener: DragSelectListener =
        (getTag(R.id.tag_drag_listener) as? DragSelectListener)
            ?: DragSelectListener(this).also {
                setTag(R.id.tag_drag_listener, it)
                addOnItemTouchListener(it)
            }
    listener.begin(position)
}

/** Attach the listener early, so it gets touches before other listeners like drag to reorder. */
fun RecyclerView.prepareDragSelect() {
    if (getTag(R.id.tag_drag_listener) != null) return
    val listener = DragSelectListener(this)
    setTag(R.id.tag_drag_listener, listener)
    addOnItemTouchListener(listener)
}
