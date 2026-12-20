/*
 * Copyright (c) 2026 Auxio Project
 * FeatherButton.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.AcrylicTheme
import org.oxycblt.auxio.ui.acrylic.Swatch
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.acrylic.tintPill
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.retro.PixelKey
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps

/**
 * Icon over a short label, no background. Holding it shows a lopsided blob (a new shape every
 * time), letting go throws off a few feathers.
 */
class FeatherButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    AppCompatTextView(context, attrs) {
    /** Keeps the blob up and bursts even when the finger lifts somewhere else. */
    var holdsTouch = false

    /** Set by gestures that count even when let go outside the key, like sliding up to shuffle. */
    var armed = false

    /** The shuffle spot above this key, if it has one. */
    var shuffleSpot: ShuffleSpot? = null

    // Read on every press, it follows the playing song in acrylic
    private val accent: Int
        get() =
            MaterialColors.getColor(
                this,
                androidx.appcompat.R.attr.colorPrimary,
                0xFFFC1B63.toInt(),
            )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob = Path()
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private var __held = false
    private var __scale = 1f
    private var __alpha = 0f
    private var __anim: ValueAnimator? = null
    private val __pixel: Boolean = context.isRetro
    // Skins that draw a key, side by side they need a gap
    private val __keyed: Boolean = __pixel || context.isGlass || context.isAcrylic

    init {
        // Pixel art gets a physical key instead of the blob and feathers
        if (__pixel) background = PixelKey(context)
        // Glass and Acrylic get a squircle key, the blob still shows on it
        if (context.isGlass) background = squircleKey(GlassTint.MILK, GlassTint.RIM)
        if (context.isAcrylic) {
            background = squircleKey(Color.WHITE, ACRYLIC_EDGE)
            tintPill((AcrylicTheme.palette ?: AcrylicPalette.DEFAULT).primary)
        }
    }

    private fun squircleKey(fill: Int, edge: Int): Drawable =
        MaterialShapeDrawable(SQUIRCLE).apply {
            fillColor = ColorStateList.valueOf(fill)
            setStroke(resources.displayMetrics.density, edge)
        }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isEnabled && !__pixel) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    armed = false
                    press()
                }
                MotionEvent.ACTION_MOVE -> if (__held && !holdsTouch && !isInside(event)) release()
                MotionEvent.ACTION_UP ->
                    if (__held) {
                        // Let go outside the key = cancelled click, no feathers
                        if (armed || isInside(event)) burst()
                        release()
                    }
                MotionEvent.ACTION_CANCEL -> release()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun isInside(event: MotionEvent): Boolean =
        event.x >= -slop && event.x <= width + slop && event.y >= -slop && event.y <= height + slop

    // Before the key's own background, so the key lands on top of it
    override fun draw(canvas: Canvas) {
        shuffleSpot?.draw(canvas)
        super.draw(canvas)
    }

    override fun onDraw(canvas: Canvas) {
        if (__alpha > 0f) {
            paint.alpha = (BLOB_ALPHA * __alpha).toInt()
            canvas.withSave {
                translate(width / 2f, height / 2f)
                scale(__scale, __scale)
                drawPath(blob, paint)
            }
        }
        super.onDraw(canvas)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Keys side by side need a gap
        val params: ViewGroup.MarginLayoutParams =
            layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (!__keyed || params.marginStart != 0) return
        val gap: Int = (3 * resources.displayMetrics.density).toInt()
        params.marginStart = gap
        params.marginEnd = gap
        layoutParams = params
    }

    override fun onDetachedFromWindow() {
        __anim?.cancel()
        __alpha = 0f
        super.onDetachedFromWindow()
    }

    private fun press() {
        __held = true
        paint.color = accent
        shapeBlob()
        __anim?.cancel()
        __alpha = 1f
        __anim =
            ValueAnimator.ofFloat(0.6f, 1f).apply {
                duration = 180
                interpolator = OvershootInterpolator(2f)
                pixelSteps(context)
                addUpdateListener {
                    __scale = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
    }

    private fun release() {
        if (!__held) return
        __held = false
        __anim?.cancel()
        __scale = 1f
        __anim =
            ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 320
                pixelSteps(context)
                addUpdateListener {
                    __alpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
    }

    // Points around a circle pushed in and out at random, then smoothed
    private fun shapeBlob() {
        val count: Int = Random.nextInt(7, 10)
        val radius: Float = height * 0.46f
        val stretch: Float = 0.95f + Random.nextFloat() * 0.2f
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        for (i in 0 until count) {
            val angle: Float = (i + Random.nextFloat() * 0.5f) * 2f * PI.toFloat() / count
            val reach: Float = radius * (0.82f + Random.nextFloat() * 0.34f)
            xs[i] = cos(angle) * reach * stretch
            ys[i] = sin(angle) * reach
        }
        blob.reset()
        blob.moveTo((xs[count - 1] + xs[0]) / 2, (ys[count - 1] + ys[0]) / 2)
        for (i in 0 until count) {
            val next: Int = (i + 1) % count
            blob.quadTo(xs[i], ys[i], (xs[i] + xs[next]) / 2, (ys[i] + ys[next]) / 2)
        }
        blob.close()
    }

    // Drawn on the window's overlay so they survive the panel closing under them
    private fun burst() {
        val root: ViewGroup = rootView as? ViewGroup ?: return
        val location = IntArray(2)
        getLocationInWindow(location)
        val feathers =
            Feathers(
                location[0] + width / 2f,
                location[1] + height / 2f,
                resources.displayMetrics.density,
                accent,
            )
        feathers.setBounds(0, 0, root.width, root.height)
        root.overlay.add(feathers)
        feathers.start { root.overlay.remove(feathers) }
    }

    private class Feathers(
        private val originX: Float,
        private val originY: Float,
        private val dp: Float,
        accent: Int,
    ) : Drawable() {
        private class Feather(
            val angle: Float,
            val travel: Float,
            val size: Float,
            val turn: Float,
            val spin: Float,
            val phase: Float,
            val color: Int,
        )

        private val colors =
            intArrayOf(accent, ColorUtils.blendARGB(accent, -1, 0.45f), 0xFFFFFFFF.toInt())
        private val feathers: List<Feather> =
            List(Random.nextInt(6, 9)) {
                Feather(
                    // Mostly upwards, spread to both sides
                    angle = -PI.toFloat() / 2 + (Random.nextFloat() - 0.5f) * 3f,
                    travel = (36 + Random.nextFloat() * 44) * dp,
                    size = (10 + Random.nextFloat() * 7) * dp,
                    turn = Random.nextFloat() * 360,
                    spin = (Random.nextFloat() - 0.5f) * 220,
                    phase = Random.nextFloat() * 2 * PI.toFloat(),
                    color = colors[Random.nextInt(colors.size)],
                )
            }
        // One unit long, scaled per feather
        private val vane =
            Path().apply {
                moveTo(-0.5f, 0f)
                cubicTo(-0.25f, -0.24f, 0.22f, -0.22f, 0.5f, 0f)
                cubicTo(0.3f, 0.07f, 0.24f, 0.06f, 0.14f, 0.07f)
                lineTo(0.2f, 0.14f)
                cubicTo(-0.05f, 0.2f, -0.3f, 0.14f, -0.5f, 0f)
                close()
            }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val quill =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.05f
            }
        private var __time = 0f

        fun start(onEnd: () -> Unit) {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 900
                interpolator = LinearInterpolator()
                addUpdateListener {
                    __time = it.animatedValue as Float
                    invalidateSelf()
                }
                doOnEnd { onEnd() }
                start()
            }
        }

        override fun draw(canvas: Canvas) {
            val out: Float = 1 - (1 - __time) * (1 - __time)
            val fade: Float = 1 - __time * __time
            for (feather in feathers) {
                val sway: Float = sin(__time * 8 + feather.phase) * 7 * dp * __time
                // Flung out first, then they drift back down
                val x: Float = originX + cos(feather.angle) * feather.travel * out + sway
                val y: Float =
                    originY + sin(feather.angle) * feather.travel * out + 34 * dp * __time * __time
                fill.color = feather.color
                fill.alpha = (200 * fade).toInt()
                quill.color = feather.color
                quill.alpha = (255 * fade).toInt()
                canvas.withSave {
                    translate(x, y)
                    rotate(feather.turn + feather.spin * out)
                    scale(feather.size, feather.size)
                    drawPath(vane, fill)
                    drawLine(-0.68f, 0f, 0.38f, 0f, quill)
                }
            }
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private companion object {
        const val BLOB_ALPHA = 85
    }
}

/** Tapping works as usual, sliding up onto the "Shuffled" bubble calls [onShuffled] instead. */
@SuppressLint("ClickableViewAccessibility")
fun FeatherButton.shuffleOnSwipeUp(onShuffled: () -> Unit) {
    holdsTouch = true
    val dp: Float = resources.displayMetrics.density
    val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    var accent = 0
    var bubble: TextView? = null
    var downY = 0f

    fun close() {
        val closing: TextView = bubble ?: return
        bubble = null
        closing.animate().alpha(0f).setDuration(120).pixelSteps(closing.context).withEndAction {
            (closing.parent as? ViewGroup)?.removeView(closing)
        }
    }

    setOnTouchListener { view, event ->
        if (!view.isEnabled) return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                downY = event.rawY
                armed = false
                accent =
                    MaterialColors.getColor(
                        view,
                        androidx.appcompat.R.attr.colorPrimary,
                        0xFFFC1B63.toInt(),
                    )
                bubble = openBubble(view, accent)
            }
            MotionEvent.ACTION_MOVE -> {
                val up: Boolean = downY - event.rawY >= 32 * dp
                if (up != armed) {
                    armed = up
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    bubble?.armBubble(up, view, accent)
                    val size: Float = if (up) 1.15f else 1f
                    bubble
                        ?.animate()
                        ?.scaleX(size)
                        ?.scaleY(size)
                        ?.setDuration(100)
                        ?.pixelSteps(view.context)
                }
            }
            MotionEvent.ACTION_UP -> {
                close()
                // Letting go off to the side or below does nothing
                val inside: Boolean =
                    event.x >= -slop &&
                        event.x <= view.width + slop &&
                        event.y >= -slop &&
                        event.y <= view.height + slop
                if (armed || inside) RetroSfx.tapped(view)
                if (armed) onShuffled() else if (inside) view.performClick()
            }
            MotionEvent.ACTION_CANCEL -> close()
        }
        true
    }
}

private fun openBubble(anchor: View, accent: Int): TextView {
    val dp: Float = anchor.resources.displayMetrics.density
    val content: ViewGroup = anchor.rootView.findViewById(android.R.id.content)
    val bubble =
        TextView(anchor.context).apply {
            setText(R.string.lbl_sel_shuffled)
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            setPadding((14 * dp).toInt(), (9 * dp).toInt(), (14 * dp).toInt(), (9 * dp).toInt())
            // Squircle like the keys, the skin's panel under it, the armed color over it
            val base: Drawable =
                context.skinPanel(0f, squircle = true)
                    ?: MaterialShapeDrawable(SQUIRCLE).apply {
                        fillColor = ColorStateList.valueOf(BUBBLE_COLOR)
                        setStroke(1.5f * dp, accent)
                    }
            val wash: MaterialShapeDrawable =
                MaterialShapeDrawable(SQUIRCLE).apply {
                    fillColor = ColorStateList.valueOf(Color.TRANSPARENT)
                }
            background = LayerDrawable(arrayOf(base, wash))
            elevation = 8 * dp
        }
    bubble.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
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
    val left: Int = at[0] - origin[0] + (anchor.width - bubble.measuredWidth) / 2
    params.leftMargin = left.coerceIn(0, max(0, content.width - bubble.measuredWidth))
    params.topMargin = at[1] - origin[1] - bubble.measuredHeight - (8 * dp).toInt()
    content.addView(bubble, params)
    bubble.alpha = 0f
    bubble.translationY = 10 * dp
    bubble.animate().alpha(1f).translationY(0f).setDuration(140).pixelSteps(bubble.context)
    return bubble
}

private fun TextView.armBubble(up: Boolean, anchor: View, accent: Int) {
    val wash: MaterialShapeDrawable =
        (background as LayerDrawable).getDrawable(1) as MaterialShapeDrawable
    // Same colors the key itself has in acrylic, the selected rows' accent wash in glass
    val fill: Int =
        when {
            context.isAcrylic -> anchor.backgroundTintList?.defaultColor ?: accent
            context.isGlass -> ColorUtils.setAlphaComponent(accent, GlassTint.ACCENT_ALPHA)
            else -> accent
        }
    val text: Int = if (context.isAcrylic) (anchor as TextView).currentTextColor else Color.WHITE
    wash.fillColor = ColorStateList.valueOf(if (up) fill else Color.TRANSPARENT)
    setTextColor(if (up) text else Color.WHITE)
}

private const val BUBBLE_COLOR = 0xF2101012.toInt()

/** Acrylic keys inside this view take [swatch]. */
fun View.tintKeys(swatch: Swatch) {
    if (this is FeatherButton) tintPill(swatch)
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).tintKeys(swatch)
}
