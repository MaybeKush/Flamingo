/*
 * Copyright (c) 2026 Auxio Project
 * EqGraphView.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.eq

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.drawPixelBall
import org.oxycblt.auxio.ui.retro.isRetro

/**
 * The equalizer curve. Drag a point to move it, double tap empty space to add one there, double tap
 * a point to remove it.
 */
class EqGraphView(context: Context) : View(context) {
    var onChanged: ((List<EqNode>) -> Unit)? = null
    var onSelected: (() -> Unit)? = null

    var nodes: List<EqNode> = emptyList()
        set(value) {
            field = value
            if (selected > value.lastIndex) selected = -1
            invalidate()
        }

    var selected = -1
        private set

    val canAdd: Boolean
        get() = nodes.size < MAX_NODES && widestGap() != null

    val canRemove: Boolean
        get() = nodes.size > MIN_NODES && selected >= 0

    private val __dp: Float = resources.displayMetrics.density
    private val __paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val __path = Path()
    private val __accent: Int =
        MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val __pad: Float = 14 * __dp
    private val __retro: Boolean = context.isRetro
    private val __unit: Float = (2 * __dp).roundToInt().toFloat()
    private val __outline: Int = context.getColor(R.color.retro_outline)
    private var __dragging = false
    // Keeps a point from jumping to the finger when grabbed off center
    private var __grabX = 0f
    private var __grabY = 0f

    private val __gestures =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    val hit: Int = nodeAt(e.x, e.y)
                    if (hit >= 0) {
                        select(hit)
                        removeSelected()
                    } else add(hzAt(e.x), dbAt(e.y))
                    __dragging = false
                    return true
                }
            },
        )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            (220 * __dp).toInt(),
        )
    }

    /** Puts a new point in the widest empty stretch, on the curve so nothing changes yet. */
    fun addInGap() {
        val hz: Float = widestGap() ?: return
        add(hz, EqCurve(nodes).at(hz.toDouble()).toFloat())
    }

    fun removeSelected() {
        if (!canRemove) return
        val next: List<EqNode> = nodes.filterIndexed { i, _ -> i != selected }
        selected = -1
        change(next)
        onSelected?.invoke()
    }

    init {
        if (__retro) {
            __paint.isAntiAlias = false
            __paint.typeface = ResourcesCompat.getFont(context, R.font.pixel)
        }
    }

    override fun onDraw(canvas: Canvas) {
        __paint.style = Paint.Style.STROKE
        __paint.strokeWidth = __dp
        __paint.color = 0x24FFFFFF
        for (db in listOf(-MAX_DB, -MAX_DB / 2, MAX_DB / 2, MAX_DB)) {
            canvas.drawLine(__pad, yOf(db), width - __pad, yOf(db), __paint)
        }
        for (hz in listOf(100f, 1000f, 10000f)) {
            canvas.drawLine(xOf(hz), yOf(MAX_DB), xOf(hz), yOf(-MAX_DB), __paint)
        }
        __paint.color = 0x60FFFFFF
        canvas.drawLine(__pad, yOf(0f), width - __pad, yOf(0f), __paint)

        __paint.style = Paint.Style.FILL
        __paint.textSize = 10 * __dp
        __paint.textAlign = Paint.Align.LEFT
        canvas.drawText("+${MAX_DB.toInt()}", __pad, yOf(MAX_DB) - 3 * __dp, __paint)
        canvas.drawText("-${MAX_DB.toInt()}", __pad, yOf(-MAX_DB) + 11 * __dp, __paint)
        __paint.textAlign = Paint.Align.CENTER
        for ((hz, label) in listOf(100f to "100", 1000f to "1k", 10000f to "10k")) {
            canvas.drawText(label, xOf(hz), height - 2 * __dp, __paint)
        }

        val curve = EqCurve(nodes)
        if (__retro) {
            drawPixel(canvas, curve)
            return
        }
        __path.reset()
        __path.moveTo(__pad, yOf(0f))
        var x: Float = __pad
        while (x < width - __pad) {
            __path.lineTo(x, yOf(curve.at(hzAt(x).toDouble()).toFloat()))
            x += 2 * __dp
        }
        __path.lineTo(width - __pad, yOf(0f))
        __paint.color = ColorUtils.setAlphaComponent(__accent, 0x30)
        canvas.drawPath(__path, __paint)
        __paint.style = Paint.Style.STROKE
        __paint.strokeWidth = 2.5f * __dp
        __paint.color = __accent
        canvas.drawPath(__path, __paint)

        // The two ends that never move
        __paint.style = Paint.Style.FILL
        __paint.color = 0x80FFFFFF.toInt()
        canvas.drawCircle(__pad, yOf(0f), 3 * __dp, __paint)
        canvas.drawCircle(width - __pad, yOf(0f), 3 * __dp, __paint)

        nodes.forEachIndexed { i, node ->
            __paint.color = if (i == selected) 0xFFFFFFFF.toInt() else __accent
            canvas.drawCircle(xOf(node.hz), yOf(node.db), 8 * __dp, __paint)
        }

        val picked: EqNode = nodes.getOrNull(selected) ?: return
        __paint.color = 0xFFFFFFFF.toInt()
        __paint.textSize = 12 * __dp
        __paint.textAlign = Paint.Align.RIGHT
        val hz: String =
            if (picked.hz < 1000) "${picked.hz.toInt()} Hz"
            else String.format(Locale.US, "%.1f kHz", picked.hz / 1000)
        canvas.drawText(
            String.format(Locale.US, "%s  %+.1f dB", hz, picked.db),
            width - __pad,
            12 * __dp,
            __paint,
        )
    }

    // Block columns under the curve, the curve as outlined blocks, nodes as pixel balls
    private fun drawPixel(canvas: Canvas, curve: EqCurve) {
        val u: Float = __unit
        val zero: Float = snap(yOf(0f))
        val left: Float = snap(__pad)
        val ys = ArrayList<Float>()
        var x: Float = left
        while (x < width - __pad) {
            ys.add(snap(yOf(curve.at(hzAt(x + u / 2).toDouble()).toFloat())))
            x += u
        }
        __paint.style = Paint.Style.FILL
        __paint.color = ColorUtils.setAlphaComponent(__accent, 0x40)
        ys.forEachIndexed { i, y ->
            canvas.drawRect(left + i * u, min(y, zero), left + (i + 1) * u, max(y, zero), __paint)
        }
        // Each column reaches back to the last one so steep parts stay joined
        for (outline in listOf(true, false)) {
            __paint.color = if (outline) __outline else __accent
            ys.forEachIndexed { i, y ->
                val last: Float = ys.getOrElse(i - 1) { y }
                val l: Float = left + i * u
                val top: Float = min(y, last) - u / 2
                val bottom: Float = max(y, last) + u * 1.5f
                if (outline) canvas.drawRect(l - u, top - u, l + u * 2, bottom + u, __paint)
                else canvas.drawRect(l, top, l + u, bottom, __paint)
            }
        }
        nodes.forEachIndexed { i, node ->
            val fill: Int = if (i == selected) context.getColor(R.color.retro_white) else __accent
            canvas.drawPixelBall(
                snap(xOf(node.hz)),
                snap(yOf(node.db)),
                6 * __dp,
                u,
                fill,
                __outline,
                __paint,
            )
        }
        val picked: EqNode = nodes.getOrNull(selected) ?: return
        __paint.color = context.getColor(R.color.retro_white)
        __paint.textSize = 12 * __dp
        __paint.textAlign = Paint.Align.RIGHT
        val hz: String =
            if (picked.hz < 1000) "${picked.hz.toInt()} Hz"
            else String.format(Locale.US, "%.1f kHz", picked.hz / 1000)
        canvas.drawText(
            String.format(Locale.US, "%s  %+.1f dB", hz, picked.db),
            width - __pad,
            12 * __dp,
            __paint,
        )
    }

    private fun snap(value: Float): Float = (value / __unit).roundToInt() * __unit

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit: Int = nodeAt(event.x, event.y)
                __dragging = hit >= 0
                if (__dragging) {
                    // Only on a point, so the dialog can still be scrolled from the graph
                    parent?.requestDisallowInterceptTouchEvent(true)
                    __grabX = xOf(nodes[hit].hz) - event.x
                    __grabY = yOf(nodes[hit].db) - event.y
                    select(hit)
                }
            }
            MotionEvent.ACTION_MOVE -> if (__dragging) move(event.x + __grabX, event.y + __grabY)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> __dragging = false
        }
        __gestures.onTouchEvent(event)
        return true
    }

    private fun select(index: Int) {
        selected = index
        invalidate()
        onSelected?.invoke()
    }

    private fun change(next: List<EqNode>) {
        nodes = next
        onChanged?.invoke(next)
    }

    private fun move(x: Float, y: Float) {
        if (selected !in nodes.indices) return
        val low: Float = nodes.getOrNull(selected - 1)?.let { it.hz * SPACING } ?: MIN_HZ
        val high: Float = nodes.getOrNull(selected + 1)?.let { it.hz / SPACING } ?: MAX_HZ
        val hz: Float = if (low >= high) nodes[selected].hz else hzAt(x).coerceIn(low, high)
        val next: MutableList<EqNode> = nodes.toMutableList()
        next[selected] = EqNode(hz, dbAt(y))
        change(next)
    }

    private fun add(hz: Float, db: Float) {
        if (nodes.size >= MAX_NODES || hz !in MIN_HZ..MAX_HZ) return
        // Too close to a neighbour for the filters to tell apart
        if (nodes.any { hz / it.hz < SPACING * 0.99f && it.hz / hz < SPACING * 0.99f }) return
        val index: Int = nodes.count { it.hz < hz }
        val next: MutableList<EqNode> = nodes.toMutableList()
        next.add(index, EqNode(hz, db))
        selected = index
        change(next)
        onSelected?.invoke()
    }

    // The middle of the biggest stretch a point still fits in, or null
    private fun widestGap(): Float? {
        var best: Float? = null
        var widest = 0f
        for (i in 0..nodes.size) {
            val low: Float = nodes.getOrNull(i - 1)?.let { it.hz * SPACING } ?: MIN_HZ
            val high: Float = nodes.getOrNull(i)?.let { it.hz / SPACING } ?: MAX_HZ
            if (high < low) continue
            val size: Float = ln(high / low)
            if (best != null && size <= widest) continue
            widest = size
            best = sqrt(low * high)
        }
        return best
    }

    private fun nodeAt(x: Float, y: Float): Int {
        var best = -1
        var nearest: Float = 28 * __dp
        nodes.forEachIndexed { i, node ->
            val distance: Float = hypot(x - xOf(node.hz), y - yOf(node.db))
            if (distance < nearest) {
                nearest = distance
                best = i
            }
        }
        return best
    }

    private fun xOf(hz: Float): Float =
        __pad + (ln(hz / LOW) / ln(HIGH / LOW)) * (width - 2 * __pad)

    private fun hzAt(x: Float): Float =
        LOW * (HIGH / LOW).pow(((x - __pad) / (width - 2 * __pad)).coerceIn(0f, 1f))

    private fun yOf(db: Float): Float = height / 2f - db / MAX_DB * (height / 2f - 18 * __dp)

    private fun dbAt(y: Float): Float =
        ((height / 2f - y) / (height / 2f - 18 * __dp) * MAX_DB).coerceIn(-MAX_DB, MAX_DB)

    private companion object {
        const val MIN_NODES = 2
        const val MAX_NODES = 10
        const val MAX_DB = 12f
        val LOW = EQ_LOW_HZ.toFloat()
        val HIGH = EQ_HIGH_HZ.toFloat()
        const val MIN_HZ = 28f
        const val MAX_HZ = 16000f
        // Half an octave between points
        const val SPACING = 1.4142f
    }
}
