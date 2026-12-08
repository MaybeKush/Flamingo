/*
 * Copyright (c) 2026 Auxio Project
 * QueueOverlay.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.queue

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import org.oxycblt.auxio.util.getAttrColorCompat

/**
 * Draws the white border around selected songs and the pink stop marker line, and lets the line be
 * dragged between songs.
 */
class QueueOverlay(
    context: Context,
    private val recycler: RecyclerView,
    // Fraction of the width, negative until it's been moved
    private var __knob: Float,
    private val onGap: (Int) -> Unit,
    private val onKnob: (Float) -> Unit,
) : RecyclerView.ItemDecoration(), RecyclerView.OnItemTouchListener {
    private val dp: Float = context.resources.displayMetrics.density
    private val border =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = 2f * dp
        }
    private val line =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary).defaultColor
            strokeWidth = 3f * dp
        }
    private val rect = RectF()
    private var selection: List<Int> = listOf()
    private var size = 0
    private var gap = -1
    private var dragging = false
    private var __y = 0f
    // Where on the knob the finger landed, so grabbing it never makes it jump
    private var __grabX = 0f
    private var __grabY = 0f
    private val autoScroll =
        object : Runnable {
            override fun run() {
                if (!dragging) return
                val edge = 72 * dp
                val step = (10 * dp).toInt()
                val dy =
                    when {
                        __y < edge -> -step
                        __y > recycler.height - edge -> step
                        else -> 0
                    }
                if (dy != 0 && recycler.canScrollVertically(dy)) {
                    recycler.scrollBy(0, dy)
                    pick()
                }
                recycler.postOnAnimation(this)
            }
        }

    fun update(selection: Set<Int>, size: Int, gap: Int) {
        this.selection = selection.sorted()
        this.size = size
        this.gap = gap
        recycler.invalidate()
    }

    override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        drawSelection(c, parent)
        drawLine(c, parent)
    }

    private fun drawSelection(c: Canvas, parent: RecyclerView) {
        if (selection.isEmpty()) return
        val inset = 1.5f * dp
        var i = 0
        while (i < selection.size) {
            var j = i
            while (j + 1 < selection.size && selection[j + 1] == selection[j] + 1) j++
            val first: Int = selection[i]
            val last: Int = selection[j]
            var top = Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            var left = 0f
            var right = parent.width.toFloat()
            for (n in 0 until parent.childCount) {
                val child = parent.getChildAt(n)
                val pos = parent.getChildAdapterPosition(child)
                if (pos < first || pos > last) continue
                top = minOf(top, child.top + child.translationY)
                bottom = maxOf(bottom, child.bottom + child.translationY)
                left = child.left + child.translationX
                right = child.right + child.translationX
            }
            if (top != Float.MAX_VALUE) {
                // The run goes past the screen, push the border off it
                val firstChild =
                    parent.findContainingViewHolder(parent.getChildAt(0))?.bindingAdapterPosition
                val lastChild =
                    parent
                        .findContainingViewHolder(parent.getChildAt(parent.childCount - 1))
                        ?.bindingAdapterPosition
                if (firstChild != null && first < firstChild) top = -4 * dp
                if (lastChild != null && last > lastChild) bottom = parent.height + 4 * dp
                rect.set(left + inset, top + inset, right - inset, bottom - inset)
                c.drawRoundRect(rect, 14 * dp, 14 * dp, border)
            }
            i = j + 1
        }
    }

    // Where the marker sits on screen, null if it's scrolled out of view
    private fun lineY(parent: RecyclerView): Float? {
        if (gap < 0 || size == 0) return null
        val pos = if (gap >= size) size - 1 else gap
        for (n in 0 until parent.childCount) {
            val child = parent.getChildAt(n)
            if (parent.getChildAdapterPosition(child) != pos) continue
            return if (gap >= size) child.bottom + child.translationY
            else child.top + child.translationY
        }
        return null
    }

    private fun drawLine(c: Canvas, parent: RecyclerView) {
        val y = lineY(parent) ?: return
        val width = if (dragging) 5f * dp else 3f * dp
        line.strokeWidth = width
        c.drawLine(0f, y, parent.width.toFloat(), y, line)
        // Plain knob, that's where it gets grabbed
        val radius: Float = if (dragging) 13f * dp else 11f * dp
        c.drawCircle(knobX(parent.width), y, radius, line)
    }

    private fun knobX(width: Int): Float {
        val inset: Float = KNOB_X * dp
        val x: Float = if (__knob < 0f) inset else __knob * width
        return x.coerceIn(inset, maxOf(inset, width - inset))
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val y = lineY(rv) ?: return false
            val x: Float = knobX(rv.width)
            if (abs(e.y - y) > 22 * dp || abs(e.x - x) > 40 * dp) return false
            dragging = true
            __grabX = e.x - x
            __grabY = e.y - y
            __y = y
            rv.parent?.requestDisallowInterceptTouchEvent(true)
            rv.postOnAnimation(autoScroll)
            rv.invalidate()
            return true
        }
        return dragging
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                __knob = (e.x - __grabX) / rv.width
                // Pinned to the ends of the line
                __knob = knobX(rv.width) / rv.width
                __y = e.y - __grabY
                rv.invalidate()
                pick()
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (__knob >= 0f) onKnob(__knob)
                rv.invalidate()
            }
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}

    private fun pick() {
        // The first row whose middle is below the finger, the line goes above it
        var next = RecyclerView.NO_POSITION
        var lastPos = RecyclerView.NO_POSITION
        for (n in 0 until recycler.childCount) {
            val child = recycler.getChildAt(n)
            val pos = recycler.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION) continue
            lastPos = maxOf(lastPos, pos)
            val middle = (child.top + child.bottom) / 2f
            if (next == RecyclerView.NO_POSITION && middle > __y) next = pos
        }
        val target = if (next != RecyclerView.NO_POSITION) next else lastPos + 1
        if (lastPos == RecyclerView.NO_POSITION) return
        val clamped = target.coerceIn(0, size)
        if (clamped != gap) onGap(clamped)
    }

    private companion object {
        const val KNOB_X = 24f
    }
}
