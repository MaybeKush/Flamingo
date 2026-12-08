/*
 * Copyright (c) 2026 Auxio Project
 * SpeedWheelView.kt is part of Auxio.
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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.oxycblt.auxio.playback.SPEED_TICKS_NORMAL

/** A speed dial turned by circling a finger around it, 1x is at the top. */
class SpeedWheelView(context: Context) : View(context) {
    var onTurned: ((Int) -> Unit)? = null

    var ticks: Int = SPEED_TICKS_NORMAL
        set(value) {
            field = value.coerceIn(MIN_TICKS, MAX_TICKS)
            invalidate()
        }

    private val __dp: Float = resources.displayMetrics.density
    private val __paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val __accent: Int =
        MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private var __lastAngle: Float? = null
    private var __leftover = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            (176 * __dp).toInt(),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val cx: Float = width / 2f
        val cy: Float = height / 2f
        val turned: Float = (ticks - SPEED_TICKS_NORMAL) * DEGREES_PER_TICK

        __paint.style = Paint.Style.STROKE
        __paint.strokeCap = Paint.Cap.ROUND
        __paint.strokeWidth = 2 * __dp
        __paint.color = 0x40FFFFFF
        var notch = 0f
        while (notch < 360f) {
            val x: Float = sin(Math.toRadians(notch.toDouble())).toFloat()
            val y: Float = -cos(Math.toRadians(notch.toDouble())).toFloat()
            canvas.drawLine(
                cx + 72 * __dp * x,
                cy + 72 * __dp * y,
                cx + 80 * __dp * x,
                cy + 80 * __dp * y,
                __paint,
            )
            notch += DEGREES_PER_TICK
        }
        canvas.drawCircle(cx, cy, 52 * __dp, __paint)

        __paint.color = __accent
        __paint.strokeWidth = 4.5f * __dp
        val radius: Float = 62 * __dp
        canvas.drawArc(
            cx - radius,
            cy - radius,
            cx + radius,
            cy + radius,
            -90f,
            turned.coerceIn(-360f, 360f),
            false,
            __paint,
        )

        __paint.style = Paint.Style.FILL
        __paint.color = 0xFFCCCCCC.toInt()
        val angle: Double = Math.toRadians(turned.toDouble())
        val reach: Float = 38 * __dp
        canvas.drawCircle(
            cx + reach * sin(angle).toFloat(),
            cy - reach * cos(angle).toFloat(),
            4 * __dp,
            __paint,
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                __lastAngle = angleOf(event)
                __leftover = 0f
            }
            MotionEvent.ACTION_MOVE -> turn(angleOf(event))
        }
        return true
    }

    // Clockwise from the top, null near the middle where it jumps around
    private fun angleOf(event: MotionEvent): Float? {
        val x: Float = event.x - width / 2f
        val y: Float = height / 2f - event.y
        if (hypot(x, y) < 14 * __dp) return null
        return Math.toDegrees(atan2(x, y).toDouble()).toFloat()
    }

    private fun turn(angle: Float?) {
        val last: Float? = __lastAngle
        __lastAngle = angle
        if (angle == null || last == null) return
        var delta: Float = angle - last
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        __leftover += delta
        val steps: Int = (__leftover / DEGREES_PER_TICK).toInt()
        if (steps == 0) return
        __leftover -= steps * DEGREES_PER_TICK
        val before: Int = ticks
        ticks += steps
        if (ticks == before) return
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onTurned?.invoke(ticks)
    }

    private companion object {
        // 0.25x to 3x
        const val MIN_TICKS = 5
        const val MAX_TICKS = 60
        const val DEGREES_PER_TICK = 15f
    }
}
