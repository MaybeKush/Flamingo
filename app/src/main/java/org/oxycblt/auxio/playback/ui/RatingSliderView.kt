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
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.FeatherButton
import org.oxycblt.auxio.ui.retro.PixelPanel
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.Sfx
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps

/**
 * Five stars that pop up while a rating star is held. [ratingAt] turns a finger position into a
 * rating, so dragging right (up when [vertical]) fills more stars.
 */
// The player's rate button lays its stars out the same way, so they line up with the slider's
const val RATING_SLOT_DP = 29.6f
const val RATING_PAD_DP = 6f
const val RATING_STAR_DP = 24f

class RatingSliderView(context: Context, private val vertical: Boolean = false) : View(context) {
    var rating = 0
        private set

    private val density: Float = resources.displayMetrics.density
    private val slot: Float = RATING_SLOT_DP * density
    private val pad: Float = RATING_PAD_DP * density
    private val starSize: Float = RATING_STAR_DP * density
    private val scales = FloatArray(STARS) { 1f }
    private val bounds = RectF()
    private val retro: Boolean = context.isRetro
    private val filled =
        ContextCompat.getDrawable(
                context,
                if (retro) R.drawable.ic_px_star_filled_24 else R.drawable.ic_star_filled_24,
            )!!
            .mutate()
    private val empty =
        ContextCompat.getDrawable(
                context,
                if (retro) R.drawable.ic_px_star_24 else R.drawable.ic_star_24,
            )!!
            .mutate()
    // Pixel art sits on a raised panel instead of the rounded pill
    private val panel: PixelPanel? = if (retro) PixelPanel(context) else null
    private val accent: Int =
        MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, 0xFFFC1B63.toInt())
    private val dim: Int = if (retro) 0xFFA2A1AA.toInt() else 0x80FFFFFF.toInt()
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2101012.toInt() }
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = accent
        }

    init {
        elevation = if (retro) 0f else 8 * density
    }

    /**
     * The rating for a touch at [position] (x, or y when upright) in this view's coordinates, 0
     * when before the first star.
     */
    fun ratingAt(position: Float): Int {
        val along: Float = if (vertical) measuredHeight - position else position
        return ceil((along - pad) / slot).toInt().coerceIn(0, STARS)
    }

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
        // Pixel art only grows it, no fade
        alpha = if (retro) 1f else 0f
        scaleX = 0.85f
        scaleY = 0.85f
        pivotX = if (vertical) measuredWidth / 2f else 0f
        pivotY = if (vertical) measuredHeight.toFloat() else height / 2f
        animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(140)
            .setInterpolator(OvershootInterpolator(1.4f))
            .pixelSteps(context)
            .start()
    }

    fun hide(onEnd: () -> Unit = {}) {
        animate().cancel()
        animate()
            .alpha(if (retro) 1f else 0f)
            .scaleX(0.9f)
            .scaleY(0.9f)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator())
            .pixelSteps(context)
            .withEndAction {
                visibility = INVISIBLE
                onEnd()
            }
            .start()
    }

    private fun pop(index: Int) {
        if (index !in 0 until STARS) return
        ValueAnimator.ofFloat(1.45f, 1f).apply {
            duration = 220
            interpolator = OvershootInterpolator(2f)
            pixelSteps(context)
            addUpdateListener {
                scales[index] = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val long: Int = (pad * 2 + slot * STARS).toInt()
        val short: Int = (36 * density).toInt()
        if (vertical) setMeasuredDimension(short, long) else setMeasuredDimension(long, short)
    }

    override fun onDraw(canvas: Canvas) {
        val radius: Float = min(width, height) / 2f
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        if (panel != null) {
            panel.setBounds(0, 0, width, height)
            panel.draw(canvas)
        } else {
            canvas.drawRoundRect(bounds, radius, radius, backgroundPaint)
            bounds.inset(strokePaint.strokeWidth / 2, strokePaint.strokeWidth / 2)
            canvas.drawRoundRect(bounds, radius, radius, strokePaint)
        }
        for (i in 0 until STARS) {
            val star = if (i < rating) filled else empty
            star.setTint(if (i < rating) accent else dim)
            val along: Float = pad + slot * (i + 0.5f)
            val half: Float = starSize / 2 * scales[i]
            val cx: Float = if (vertical) width / 2f else along
            val cy: Float = if (vertical) height - along else height / 2f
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

/**
 * The player's rating star, but upright: hold and slide up to rate. A plain tap leaves the stars up
 * so one can be picked, since it could be rating a lot of songs at once.
 */
@SuppressLint("ClickableViewAccessibility")
fun FeatherButton.rateOnHold(
    back: OnBackPressedDispatcher,
    current: () -> Int,
    onRate: (Int) -> Unit,
) {
    holdsTouch = true
    val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    var popup: RatingPopup? = null
    var downY = 0f
    var dragging = false
    setOnTouchListener { view, event ->
        if (!view.isEnabled) return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                downY = event.rawY
                dragging = false
                popup = RatingPopup(view, current(), onRate).apply { open(back) }
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                RetroSfx.tapped(view)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.rawY - downY) >= slop) {
                    dragging = true
                    armed = true
                }
                if (dragging) popup?.track(event.rawY)
            }
            MotionEvent.ACTION_UP -> if (dragging) popup?.finish()
            MotionEvent.ACTION_CANCEL -> popup?.close()
        }
        true
    }
}

// The upright slider over a see-through layer that closes it when tapped
private class RatingPopup(
    private val anchor: View,
    private val current: Int,
    private val onRate: (Int) -> Unit,
) {
    private val content: ViewGroup = anchor.rootView.findViewById(android.R.id.content)
    private val scrim = FrameLayout(anchor.context)
    private val slider = RatingSliderView(anchor.context, vertical = true)
    private val backCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = close()
        }
    private var __top = 0f

    @SuppressLint("ClickableViewAccessibility")
    fun open(back: OnBackPressedDispatcher) {
        slider.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val at = IntArray(2)
        val origin = IntArray(2)
        anchor.getLocationOnScreen(at)
        content.getLocationOnScreen(origin)
        val params =
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.LEFT,
            )
        params.leftMargin = at[0] - origin[0] + (anchor.width - slider.measuredWidth) / 2
        params.topMargin = at[1] - origin[1] + anchor.height - slider.measuredHeight
        __top = (origin[1] + params.topMargin).toFloat()
        scrim.addView(slider, params)
        content.addView(
            scrim,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        slider.setRating(current)
        slider.show()
        back.addCallback(backCallback)
        scrim.setOnClickListener { close() }
        // Only reached once the finger that opened it is gone
        var downY = 0f
        var moved = false
        slider.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    moved = false
                    track(event.rawY)
                }
                MotionEvent.ACTION_MOVE -> {
                    val slop: Int = ViewConfiguration.get(slider.context).scaledTouchSlop
                    if (abs(event.rawY - downY) >= slop) moved = true
                    track(event.rawY)
                }
                // Tapping the star it already has takes it off, like in the player
                MotionEvent.ACTION_UP ->
                    finish(if (!moved && slider.rating == current) 0 else slider.rating)
            }
            true
        }
    }

    fun track(rawY: Float) {
        val before: Int = slider.rating
        slider.setRating(slider.ratingAt(rawY - __top))
        if (slider.rating == before) return
        slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        RetroSfx.play(Sfx.CLICK)
    }

    fun finish(rating: Int = slider.rating) {
        onRate(rating)
        close()
    }

    fun close() {
        backCallback.remove()
        scrim.isClickable = false
        slider.setOnTouchListener(null)
        slider.hide { content.removeView(scrim) }
    }
}
