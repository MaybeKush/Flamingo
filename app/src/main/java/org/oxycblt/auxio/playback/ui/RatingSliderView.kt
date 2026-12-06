/*
 * Copyright (c) 2026 Auxio Project
 * RatingSliderView.kt is part of Auxio.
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

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import kotlin.math.ceil
import org.oxycblt.auxio.R

/**
 * Row of five stars that pops up while the rating star is held. [ratingAt] turns a finger position
 * into a rating, so dragging right fills more stars.
 */
class RatingSliderView(context: Context) : View(context) {
    var rating = 0
        private set

    private val density: Float = resources.displayMetrics.density
    private val slot: Float = 40 * density
    private val pad: Float = 6 * density
    private val starSize: Float = 24 * density
    private val scales = FloatArray(STARS) { 1f }
    private val bounds = RectF()
    private val filled = ContextCompat.getDrawable(context, R.drawable.ic_star_filled_24)!!.mutate()
    private val empty = ContextCompat.getDrawable(context, R.drawable.ic_star_24)!!.mutate()
    private val accent: Int =
        MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, 0xFFFC1B63.toInt())
    private val dim: Int = 0x80FFFFFF.toInt()
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2101012.toInt() }
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = accent
        }

    init {
        elevation = 8 * density
    }

    /** The rating for a touch [x] in this view's coordinates, 0 when left of the first star. */
    fun ratingAt(x: Float): Int = ceil((x - pad) / slot).toInt().coerceIn(0, STARS)

    fun setRating(value: Int) {
        val next: Int = value.coerceIn(0, STARS)
        if (next == rating) return
        val old: Int = rating
        rating = next
        // The star that changed bounces, whether it lit up or went out
        pop(if (next > old) next - 1 else old - 1)
        invalidate()
    }

    fun show() {
        animate().cancel()
        visibility = VISIBLE
        alpha = 0f
        scaleX = 0.85f
        scaleY = 0.85f
        pivotX = 0f
        pivotY = height / 2f
        animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(140)
            .setInterpolator(OvershootInterpolator(1.4f))
            .start()
    }

    fun hide() {
        animate().cancel()
        animate()
            .alpha(0f)
            .scaleX(0.9f)
            .scaleY(0.9f)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { visibility = INVISIBLE }
            .start()
    }

    private fun pop(index: Int) {
        if (index !in 0 until STARS) return
        ValueAnimator.ofFloat(1.45f, 1f).apply {
            duration = 220
            interpolator = OvershootInterpolator(2f)
            addUpdateListener {
                scales[index] = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width: Int = (pad * 2 + slot * STARS).toInt()
        val height: Int = (36 * density).toInt()
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        val radius: Float = height / 2f
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(bounds, radius, radius, backgroundPaint)
        bounds.inset(strokePaint.strokeWidth / 2, strokePaint.strokeWidth / 2)
        canvas.drawRoundRect(bounds, radius, radius, strokePaint)
        for (i in 0 until STARS) {
            val star = if (i < rating) filled else empty
            star.setTint(if (i < rating) accent else dim)
            val cx: Float = pad + slot * (i + 0.5f)
            val half: Float = starSize / 2 * scales[i]
            val cy: Float = height / 2f
            star.setBounds(
                (cx - half).toInt(),
                (cy - half).toInt(),
                (cx + half).toInt(),
                (cy + half).toInt(),
            )
            star.draw(canvas)
        }
    }

    private companion object {
        const val STARS = 5
    }
}
