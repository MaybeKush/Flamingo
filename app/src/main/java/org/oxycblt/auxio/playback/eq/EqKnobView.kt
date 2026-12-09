/*
 * Copyright (c) 2026 Auxio Project
 * EqKnobView.kt is part of Auxio.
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
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.color.MaterialColors
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.drawPixelBall
import org.oxycblt.auxio.ui.retro.isRetro

/** A tone knob turned by circling a finger around it, double tap puts it back to 0. */
class EqKnobView(context: Context, private val label: String) : View(context) {
    var onTurned: ((Float) -> Unit)? = null

    var db: Float = 0f
        set(value) {
            field = value.coerceIn(-MAX_DB, MAX_DB)
            __degrees = field / MAX_DB * HALF_SWEEP
            invalidate()
        }

    private val __dp: Float = resources.displayMetrics.density
    private val __paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val __accent: Int =
        MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private var __degrees = 0f
    private var __lastAngle: Float? = null
    private val __retro: Boolean = context.isRetro
    private val __unit: Float = (2 * __dp).roundToInt().toFloat()
    private val __outline: Int = context.getColor(R.color.retro_outline)

    private val __gestures =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    db = 0f
                    onTurned?.invoke(0f)
                    return true
                }
            },
        )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((112 * __dp).toInt(), (132 * __dp).toInt())
    }

    init {
        if (__retro) {
            __paint.isAntiAlias = false
            __paint.typeface = ResourcesCompat.getFont(context, R.font.pixel)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (__retro) {
            drawPixel(canvas)
            return
        }
        val cx: Float = width / 2f
        val cy: Float = width / 2f
        val radius: Float = 44 * __dp
        val turned: Float = db / MAX_DB * HALF_SWEEP

        __paint.style = Paint.Style.STROKE
        __paint.strokeCap = Paint.Cap.ROUND
        __paint.strokeWidth = 5 * __dp
        __paint.color = 0x30FFFFFF
        canvas.drawArc(
            cx - radius,
            cy - radius,
            cx + radius,
            cy + radius,
            -90f - HALF_SWEEP,
            HALF_SWEEP * 2,
            false,
            __paint,
        )
        __paint.color = __accent
        canvas.drawArc(
            cx - radius,
            cy - radius,
            cx + radius,
            cy + radius,
            -90f,
            turned,
            false,
            __paint,
        )

        __paint.style = Paint.Style.FILL
        __paint.color = 0xFFCCCCCC.toInt()
        val angle: Double = Math.toRadians(turned.toDouble())
        val reach: Float = 30 * __dp
        canvas.drawCircle(
            cx + reach * sin(angle).toFloat(),
            cy - reach * cos(angle).toFloat(),
            4 * __dp,
            __paint,
        )
        __paint.textAlign = Paint.Align.CENTER
        __paint.textSize = 12 * __dp
        canvas.drawText(String.format(Locale.US, "%+.1f", db), cx, cy + 4 * __dp, __paint)
        __paint.textSize = 14 * __dp
        canvas.drawText(label, cx, height - 6 * __dp, __paint)
    }

    // Ring of blocks for the range, a raised pixel knob, a block for the pointer
    private fun drawPixel(canvas: Canvas) {
        val u: Float = __unit
        val cx: Float = snap(width / 2f)
        val cy: Float = cx
        val turned: Float = db / MAX_DB * HALF_SWEEP
        __paint.style = Paint.Style.FILL
        var at: Float = -HALF_SWEEP
        while (at <= HALF_SWEEP + 0.1f) {
            val rad: Double = Math.toRadians(at.toDouble())
            val lit: Boolean = if (turned >= 0f) at in 0f..turned else at in turned..0f
            block(
                canvas,
                snap(cx + 44 * __dp * sin(rad).toFloat()),
                snap(cy - 44 * __dp * cos(rad).toFloat()),
                u * 2,
                if (lit) __accent else context.getColor(R.color.retro_button),
            )
            at += 15f
        }
        canvas.drawPixelBall(
            cx,
            cy,
            30 * __dp,
            u,
            context.getColor(R.color.retro_button),
            __outline,
            __paint,
        )
        val angle: Double = Math.toRadians(turned.toDouble())
        block(
            canvas,
            snap(cx + 20 * __dp * sin(angle).toFloat()),
            snap(cy - 20 * __dp * cos(angle).toFloat()),
            u * 1.5f,
            context.getColor(R.color.retro_white),
        )
        __paint.textAlign = Paint.Align.CENTER
        __paint.textSize = 12 * __dp
        shadowText(canvas, String.format(Locale.US, "%+.1f", db), cx, cy + 4 * __dp)
        __paint.textSize = 14 * __dp
        shadowText(canvas, label, cx, height - 6 * __dp)
    }

    private fun block(canvas: Canvas, x: Float, y: Float, half: Float, fill: Int) {
        val u: Float = __unit
        __paint.color = __outline
        canvas.drawRect(x - half - u, y - half - u, x + half + u, y + half + u, __paint)
        __paint.color = fill
        canvas.drawRect(x - half, y - half, x + half, y + half, __paint)
    }

    private fun shadowText(canvas: Canvas, text: String, x: Float, y: Float) {
        __paint.color = __outline
        canvas.drawText(text, x + __unit, y + __unit, __paint)
        __paint.color = context.getColor(R.color.retro_white)
        canvas.drawText(text, x, y, __paint)
    }

    private fun snap(value: Float): Float = (value / __unit).roundToInt() * __unit

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                __lastAngle = angleOf(event)
            }
            MotionEvent.ACTION_MOVE -> turn(angleOf(event))
        }
        __gestures.onTouchEvent(event)
        return true
    }

    // Clockwise from the top, null near the middle where it jumps around
    private fun angleOf(event: MotionEvent): Float? {
        val x: Float = event.x - width / 2f
        val y: Float = width / 2f - event.y
        if (hypot(x, y) < 12 * __dp) return null
        return Math.toDegrees(atan2(x, y).toDouble()).toFloat()
    }

    private fun turn(angle: Float?) {
        val last: Float? = __lastAngle
        __lastAngle = angle
        if (angle == null || last == null) return
        var delta: Float = angle - last
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        __degrees = (__degrees + delta).coerceIn(-HALF_SWEEP, HALF_SWEEP)
        // Half dB steps
        val next: Float = (__degrees / HALF_SWEEP * MAX_DB * 2).roundToInt() / 2f
        if (next == db) return
        // The setter snaps to the step, keep the leftover part
        val exact: Float = __degrees
        db = next
        __degrees = exact
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onTurned?.invoke(next)
    }

    private companion object {
        const val MAX_DB = 12f
        const val HALF_SWEEP = 135f
    }
}
