/*
 * Copyright (c) 2026 Auxio Project
 * SleepWheelView.kt is part of Auxio.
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
import android.graphics.Color
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** A dial turned by circling a finger around it. One lap is an hour, each lap gets its own ring. */
class SleepWheelView(context: Context) : View(context) {
    var onTurned: ((Int) -> Unit)? = null

    var minutes: Int = 0
        set(value) {
            field = value.coerceIn(0, MAX_MINUTES)
            __degrees = field * DEGREES_PER_MINUTE
            invalidate()
        }

    private val __dp: Float = resources.displayMetrics.density
    private val __paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var __degrees = 0f
    private var __lastAngle: Float? = null

    init {
        // Glow around the rings doesn't draw on hardware layers before Android 9
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            (192 * __dp).toInt(),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val cx: Float = width / 2f
        val cy: Float = height / 2f

        __paint.clearShadowLayer()
        __paint.style = Paint.Style.STROKE
        __paint.strokeWidth = 2 * __dp
        __paint.color = 0x24FFFFFF
        canvas.drawCircle(cx, cy, 52 * __dp, __paint)

        val turned: Float = minutes * DEGREES_PER_MINUTE
        // Blue when short, through purple, red at the full four hours
        val hue: Float = 228f + 132f * minutes / MAX_MINUTES
        val tint: Int = Color.HSVToColor(floatArrayOf(hue % 360f, 1f, 1f))
        __paint.color = tint
        __paint.strokeWidth = 4.5f * __dp
        __paint.strokeCap = Paint.Cap.ROUND
        __paint.setShadowLayer(7 * __dp, 0f, 0f, tint)
        for (lap in 0 until LAPS) {
            val sweep: Float = (turned - lap * 360f).coerceAtMost(360f)
            if (sweep <= 0f) break
            val radius: Float = (59 + 8 * lap) * __dp
            canvas.drawArc(
                cx - radius,
                cy - radius,
                cx + radius,
                cy + radius,
                -90f,
                sweep,
                false,
                __paint,
            )
        }

        __paint.clearShadowLayer()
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
        __degrees = (__degrees + delta).coerceIn(0f, LAPS * 360f)
        val next: Int = (__degrees / DEGREES_PER_MINUTE).roundToInt()
        if (next == minutes) return
        // Not through the setter, that would drop the leftover part of a minute
        val exact: Float = __degrees
        minutes = next
        __degrees = exact
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onTurned?.invoke(next)
    }

    private companion object {
        const val LAPS = 4
        const val MAX_MINUTES = 240
        const val DEGREES_PER_MINUTE = 6f
    }
}
