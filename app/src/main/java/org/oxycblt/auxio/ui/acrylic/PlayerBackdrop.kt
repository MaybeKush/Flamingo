/*
 * Copyright (c) 2026 Auxio Project
 * PlayerBackdrop.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.acrylic

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.core.graphics.ColorUtils

const val COLOR_FADE_MS = 600L
private const val COLOR_STEP_MS = 30L

/**
 * The player's background. Flat down to [seam] so the cover can fade into it, then darkening, with
 * blobs of the cover's other colors.
 *
 * @param edgeToEdge Whether the cover fills the top, otherwise the top blends into the status bar
 */
class PlayerBackdrop(private val edgeToEdge: Boolean) : Drawable() {
    private val paint = Paint(Paint.DITHER_FLAG)

    var palette: AcrylicPalette = AcrylicPalette.DEFAULT
        set(value) {
            field = value
            invalidateSelf()
        }

    var seam: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        val bounds: Rect = bounds
        if (bounds.isEmpty) return
        val height: Float = bounds.height().toFloat()
        paint.shader =
            LinearGradient(0f, 0f, 0f, height, colors(), stops(height), Shader.TileMode.CLAMP)
        canvas.drawRect(bounds, paint)
        for (spot in spots(bounds, height)) canvas.drawBlob(spot.x, spot.y, spot.radius, spot.color)
    }

    /** What the backdrop shows at [x], [y] (from its top left), for picking button colors. */
    fun colorAt(x: Float, y: Float): Int {
        val height: Float = bounds.height().toFloat()
        if (height <= 0f) return palette.edge
        var color: Int = gradientAt(colors(), stops(height), y / height)
        for (spot in spots(bounds, height)) {
            color = blobOver(color, x, y, spot.x, spot.y, spot.radius, spot.color)
        }
        return color
    }

    private fun colors(): IntArray =
        intArrayOf(if (edgeToEdge) palette.edge else palette.floor, palette.edge, palette.floor)

    private fun stops(height: Float): FloatArray =
        floatArrayOf(0f, (seam / height).coerceIn(0.05f, 0.9f), 1f)

    private class Spot(val x: Float, val y: Float, val radius: Float, val color: Int)

    // Sized to die out before the seam, or the fade above would show a band
    private fun spots(bounds: Rect, height: Float): List<Spot> {
        val flat: Float = (seam / height).coerceIn(0.05f, 0.9f)
        val room: Float = height * (1f - flat)
        return listOf(
            Spot(
                bounds.right.toFloat(),
                height * flat + room * 0.45f,
                room * 0.45f,
                ColorUtils.setAlphaComponent(palette.secondary.glow, 0x66),
            ),
            Spot(
                bounds.left.toFloat(),
                height * flat + room * 0.6f,
                room * 0.5f,
                ColorUtils.setAlphaComponent(palette.tertiary.glow, 0x4D),
            ),
        )
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** Slides from the old colors to the new ones instead of snapping. */
class PaletteAnimator(
    private val visible: () -> Boolean = { true },
    private val apply: (AcrylicPalette) -> Unit,
) {
    private var __shown: AcrylicPalette? = null
    private var __animator: ValueAnimator? = null

    fun show(palette: AcrylicPalette) {
        __animator?.cancel()
        val from: AcrylicPalette? = __shown
        // Nobody sees a hidden one slide
        if (from == null || from == palette || !visible()) {
            __shown = palette
            apply(palette)
            return
        }
        __animator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = COLOR_FADE_MS
                var last = 0L
                addUpdateListener {
                    val ratio: Float = it.animatedValue as Float
                    val now: Long = SystemClock.uptimeMillis()
                    // Coloring everything costs too much to do on every frame
                    if (ratio < 1f && now - last < COLOR_STEP_MS) return@addUpdateListener
                    last = now
                    val step: AcrylicPalette = from.blend(palette, ratio)
                    __shown = step
                    apply(step)
                }
                start()
            }
    }

    fun cancel() {
        __animator?.cancel()
        __animator = null
    }
}
