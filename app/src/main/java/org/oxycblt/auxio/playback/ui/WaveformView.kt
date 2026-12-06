/*
 * Copyright (c) 2026 Auxio Project
 * WaveformView.kt is part of Auxio.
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
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors

class WaveformView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    View(context, attrs, defStyleAttr) {
    private val __playedPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color =
                MaterialColors.getColor(this@WaveformView, androidx.appcompat.R.attr.colorPrimary)
        }
    private val __restPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color =
                MaterialColors.getColor(
                    this@WaveformView,
                    com.google.android.material.R.attr.colorOutline,
                )
            alpha = 150
        }
    private val __bar = RectF()
    private val barWidth = resources.displayMetrics.density * 5f
    private val gap = resources.displayMetrics.density * 3f
    // Keeps the tallest bars off the view edges so nothing gets clipped
    private val verticalInset = resources.displayMetrics.density * 6f
    private val emptyPeaks = FloatArray(1)

    var peaks: FloatArray? = null
        set(value) {
            field = value
            invalidate()
        }

    // 0..1
    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var onScrubStart: (() -> Unit)? = null
    var onScrub: ((Float) -> Unit)? = null
    var onScrubEnd: ((Float) -> Unit)? = null

    override fun onDraw(canvas: Canvas) {
        drawBars(canvas, __restPaint)
        // Fill is a clip over the same bars so it grows smoothly instead of bar by bar
        val progressX: Float = progress * width
        if (progressX <= 0f) return
        canvas.save()
        canvas.clipRect(0f, 0f, progressX, height.toFloat())
        drawBars(canvas, __playedPaint)
        canvas.restore()
    }

    private fun drawBars(canvas: Canvas, paint: Paint) {
        val data = peaks ?: emptyPeaks
        val count = ((width + gap) / (barWidth + gap)).toInt().coerceAtLeast(1)
        val mid = height / 2f
        val usable = (mid - verticalInset).coerceAtLeast(barWidth / 2f)
        // Spread the leftover width evenly so the bars sit centred
        val startX = ((width - (count * (barWidth + gap) - gap)) / 2f).coerceAtLeast(0f)
        for (i in 0 until count) {
            val from = i * data.size / count
            val to = ((i + 1) * data.size / count).coerceAtLeast(from + 1).coerceAtMost(data.size)
            var peak = 0f
            for (j in from until to) if (data[j] > peak) peak = data[j]
            val half = (peak.coerceIn(0f, 1f) * usable).coerceAtLeast(barWidth / 2f)
            val left = startX + i * (barWidth + gap)
            __bar.set(left, mid - half, left + barWidth, mid + half)
            canvas.drawRoundRect(__bar, barWidth / 3f, barWidth / 3f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val fraction = (event.x / width).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                onScrubStart?.invoke()
                progress = fraction
                onScrub?.invoke(fraction)
            }
            MotionEvent.ACTION_MOVE -> {
                progress = fraction
                onScrub?.invoke(fraction)
            }
            MotionEvent.ACTION_UP -> {
                progress = fraction
                onScrubEnd?.invoke(fraction)
            }
            MotionEvent.ACTION_CANCEL -> onScrubEnd?.invoke(fraction)
        }
        return true
    }
}
