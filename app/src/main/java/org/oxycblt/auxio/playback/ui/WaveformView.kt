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
import kotlin.math.roundToInt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.Sfx
import org.oxycblt.auxio.ui.retro.isRetro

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
    private val __retro: Boolean = context.isRetro
    private val __outlinePaint = Paint().apply { color = context.getColor(R.color.retro_outline) }
    private val __shinePaint = Paint().apply { color = 0x59FFFFFF }
    private val __shadePaint = Paint().apply { color = 0x4D000000 }
    private val __palePaint = Paint().apply { color = 0x40FFFFFF }
    // One pixel of the pixel art, whole screen pixels so the edges stay crisp
    private val __unit: Float = resources.displayMetrics.density.roundToInt().toFloat()
    private val barWidth = resources.displayMetrics.density * 5f
    private val gap = resources.displayMetrics.density * 3f
    // Its own size, not the view's, so the layout around it stays where it is
    private val reach = resources.displayMetrics.density * 67f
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

    // Where the song really is while a finger drags the bar elsewhere, 0..1
    var playing: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            if (__scrubbing) invalidate()
        }

    private var __scrubbing = false
    private val __marker = ScrubMarker(context)

    fun setColors(played: Int, rest: Int) {
        __playedPaint.color = played
        __restPaint.color = rest
        invalidate()
    }

    init {
        if (__retro) {
            __playedPaint.isAntiAlias = false
            __restPaint.isAntiAlias = false
        }
    }

    var onScrubStart: (() -> Unit)? = null
    var onScrub: ((Float) -> Unit)? = null
    var onScrubEnd: ((Float) -> Unit)? = null
    var onScrubCancel: (() -> Unit)? = null

    override fun onDraw(canvas: Canvas) {
        drawBars(canvas, __restPaint)
        // Fill is a clip over the same bars so it grows smoothly instead of bar by bar
        val progressX: Float = progress * width
        if (progressX > 0f) {
            canvas.save()
            // Only cuts sideways, pixel outlines go a bit past the reach
            val mid: Float = height * CENTER
            canvas.clipRect(0f, mid - reach * 2, progressX, mid + reach * 2)
            drawBars(canvas, __playedPaint)
            canvas.restore()
        }
        if (__scrubbing)
            __marker.draw(
                canvas,
                playing * width,
                __marker.height + resources.displayMetrics.density * 4f,
                __playedPaint.color,
            )
    }

    private fun drawBars(canvas: Canvas, paint: Paint) {
        val data = peaks ?: emptyPeaks
        val count = ((width + gap) / (barWidth + gap)).toInt().coerceAtLeast(1)
        val mid: Float = height * CENTER
        // Spread the leftover width evenly so the bars sit centred
        val startX = ((width - (count * (barWidth + gap) - gap)) / 2f).coerceAtLeast(0f)
        for (i in 0 until count) {
            val from = i * data.size / count
            val to = ((i + 1) * data.size / count).coerceAtLeast(from + 1).coerceAtMost(data.size)
            var peak = 0f
            for (j in from until to) if (data[j] > peak) peak = data[j]
            val half = (peak.coerceIn(0f, 1f) * reach).coerceAtLeast(barWidth / 2f)
            val left = startX + i * (barWidth + gap)
            if (__retro) {
                // Steps of one block, square ends
                val step: Float = barWidth * 0.8f
                val snapped: Float = (half / step).roundToInt().coerceAtLeast(1) * step
                drawPixelBar(canvas, paint, left, mid - snapped, left + barWidth, mid + snapped)
                continue
            }
            __bar.set(left, mid - half, left + barWidth, mid + half)
            canvas.drawRoundRect(__bar, barWidth / 3f, barWidth / 3f, paint)
        }
    }

    // Dark outline, lit left edge and top, shaded right edge and bottom
    private fun drawPixelBar(canvas: Canvas, paint: Paint, l: Float, t: Float, r: Float, b: Float) {
        val u: Float = __unit
        // Twice as thick as the bevel
        val o: Float = u * 2f
        // Strips, not a block under it, the grey bars are see-through
        canvas.drawRect(l - o, t - o, r + o, t, __outlinePaint)
        canvas.drawRect(l - o, b, r + o, b + o, __outlinePaint)
        canvas.drawRect(l - o, t, l, b, __outlinePaint)
        canvas.drawRect(r, t, r + o, b, __outlinePaint)
        canvas.drawRect(l, t, r, b, paint)
        // Top half a bit whiter
        canvas.drawRect(l, t, r, (t + b) / 2f, __palePaint)
        canvas.drawRect(l, t, l + u, b - u, __shinePaint)
        canvas.drawRect(l + u, t, r, t + u, __shinePaint)
        canvas.drawRect(r - u, t + u, r, b, __shadePaint)
        canvas.drawRect(l, b - u, r - u, b, __shadePaint)
    }

    private companion object {
        // A bit above the middle, the time pills are at the bottom
        // The transport margin in dimens follows it
        const val CENTER = 0.41375f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val fraction = (event.x / width).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                __scrubbing = true
                onScrubStart?.invoke()
                progress = fraction
                onScrub?.invoke(fraction)
            }
            MotionEvent.ACTION_MOVE -> {
                progress = fraction
                onScrub?.invoke(fraction)
            }
            MotionEvent.ACTION_UP -> {
                __scrubbing = false
                progress = fraction
                onScrubEnd?.invoke(fraction)
                RetroSfx.play(Sfx.CLICK)
            }
            MotionEvent.ACTION_CANCEL -> {
                __scrubbing = false
                invalidate()
                onScrubCancel?.invoke()
            }
        }
        return true
    }
}
