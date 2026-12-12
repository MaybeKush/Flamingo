/*
 * Copyright (c) 2026 Auxio Project
 * ScrubMarker.kt is part of Auxio.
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
import android.graphics.Path
import kotlin.math.roundToInt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.isRetro

/** The upside down triangle shown over a seekbar while dragging, pointing at what's playing. */
class ScrubMarker(context: Context) {
    private val __retro: Boolean = context.isRetro
    private val __dp: Float = context.resources.displayMetrics.density
    private val __unit: Float = __dp.roundToInt().coerceAtLeast(1).toFloat()
    private val __step: Float = (__dp * 1.5f).roundToInt().coerceAtLeast(1).toFloat()
    private val __paint = Paint()
    private val __path = Path()
    private val __outline: Int = context.getColor(R.color.retro_outline)

    /** Space it takes above the tip, outline included. */
    val height: Float
        get() = if (__retro) ROWS * __step + __unit * 2 else HEIGHT_DP * __dp + __dp

    /** [tipY] is where the point ends, [cx] the middle. */
    fun draw(canvas: Canvas, cx: Float, tipY: Float, color: Int) {
        if (__retro) drawPixels(canvas, cx, tipY, color) else drawSmooth(canvas, cx, tipY, color)
    }

    private fun drawPixels(canvas: Canvas, cx: Float, tipY: Float, color: Int) {
        // Outline pass first, every row one unit bigger, then the fill over it
        for (pass in 0..1) {
            __paint.color = if (pass == 0) __outline else color
            val grow: Float = if (pass == 0) __unit else 0f
            for (i in 0 until ROWS) {
                val half: Float = (ROWS - i) * __step
                val top: Float = tipY - (ROWS - i) * __step
                canvas.drawRect(
                    cx - half - grow,
                    top - grow,
                    cx + half + grow,
                    top + __step + grow,
                    __paint,
                )
            }
        }
    }

    private fun drawSmooth(canvas: Canvas, cx: Float, tipY: Float, color: Int) {
        val half: Float = WIDTH_DP * __dp / 2f
        val top: Float = tipY - HEIGHT_DP * __dp
        __path.rewind()
        __path.moveTo(cx - half, top)
        __path.lineTo(cx + half, top)
        __path.lineTo(cx, tipY)
        __path.close()
        // Dark halo so it reads over bars of its own colour
        __paint.isAntiAlias = true
        __paint.style = Paint.Style.STROKE
        __paint.strokeWidth = __dp * 2f
        __paint.strokeJoin = Paint.Join.ROUND
        __paint.color = HALO
        canvas.drawPath(__path, __paint)
        __paint.style = Paint.Style.FILL
        __paint.color = color
        canvas.drawPath(__path, __paint)
    }

    private companion object {
        const val ROWS = 4
        const val WIDTH_DP = 12f
        const val HEIGHT_DP = 7f
        const val HALO = 0x99000000.toInt()
    }
}
