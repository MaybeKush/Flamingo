/*
 * Copyright (c) 2026 Auxio Project
 * PixelProgressIndicator.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.retro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlin.math.roundToInt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.playback.ui.ScrubMarker

/**
 * The mini player's progress line. Looks like the stock one everywhere but Retro, where it becomes
 * a row of outlined blocks like the waveform bars.
 */
class PixelProgressIndicator
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.linearProgressIndicatorStyle,
) : LinearProgressIndicator(context, attrs, defStyleAttr) {
    private val __retro: Boolean = context.isRetro
    private val __unit: Float = resources.displayMetrics.density.roundToInt().toFloat()
    private val __wall: Float = __unit * 2f
    private val __blockWidth: Float = __unit * 5f
    private val __blockHeight: Float = __unit * 3f
    private val __outlinePaint = Paint().apply { color = context.getColor(R.color.retro_outline) }
    private val __fillPaint = Paint()
    private val __shinePaint = Paint().apply { color = 0x59FFFFFF }
    private val __shadePaint = Paint().apply { color = 0x4D000000 }

    private val __marker = ScrubMarker(context)

    /** Where the song really is while a finger drags the bar elsewhere, same unit as [max]. */
    var marker: Int = -1
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!__retro) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(
            View.resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            (__blockHeight + __wall * 2f).toInt(),
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (__retro) drawBlocks(canvas) else super.onDraw(canvas)
        drawMarker(canvas)
    }

    private fun drawMarker(canvas: Canvas) {
        if (marker < 0) return
        val fraction: Float = (marker.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f)
        val color: Int = indicatorColor.firstOrNull() ?: return
        if (!__retro) {
            val barTop: Float = (height - trackThickness) / 2f
            __marker.draw(canvas, fraction * width, barTop - __unit, color)
            return
        }
        val pitch: Float = __blockWidth + __wall
        val count: Int = ((width - __wall) / pitch).toInt()
        if (count < 1) return
        val startX: Float = (width - (count * pitch + __wall)) / 2f
        val top: Float = (height - (__blockHeight + __wall * 2f)) / 2f
        __marker.draw(canvas, startX + fraction * (count * pitch + __wall), top, color)
    }

    private fun drawBlocks(canvas: Canvas) {
        val pitch: Float = __blockWidth + __wall
        val count: Int = ((width - __wall) / pitch).toInt()
        if (count < 1) return
        val startX: Float = (width - (count * pitch + __wall)) / 2f
        val endX: Float = startX + count * pitch + __wall
        val top: Float = (height - (__blockHeight + __wall * 2f)) / 2f
        val bodyTop: Float = top + __wall
        val bodyBottom: Float = bodyTop + __blockHeight
        val played: Int = ((progress.toFloat() / max.coerceAtLeast(1)) * count).roundToInt()
        // Strips, not a panel under it, the unplayed blocks are see-through
        canvas.drawRect(startX, top, endX, bodyTop, __outlinePaint)
        canvas.drawRect(startX, bodyBottom, endX, bodyBottom + __wall, __outlinePaint)
        for (i in 0..count) canvas.drawRect(
            startX + i * pitch,
            bodyTop,
            startX + i * pitch + __wall,
            bodyBottom,
            __outlinePaint,
        )
        for (i in 0 until count) {
            val left: Float = startX + i * pitch + __wall
            val right: Float = left + __blockWidth
            val isPlayed: Boolean = i < played
            __fillPaint.color = if (isPlayed) indicatorColor.firstOrNull() ?: 0 else trackColor
            canvas.drawRect(left, bodyTop, right, bodyBottom, __fillPaint)
            if (!isPlayed) continue
            canvas.drawRect(left, bodyTop, left + __unit, bodyBottom - __unit, __shinePaint)
            canvas.drawRect(left + __unit, bodyTop, right, bodyTop + __unit, __shinePaint)
            canvas.drawRect(right - __unit, bodyTop + __unit, right, bodyBottom, __shadePaint)
            canvas.drawRect(left, bodyBottom - __unit, right - __unit, bodyBottom, __shadePaint)
        }
    }
}
