/*
 * Copyright (c) 2026 Auxio Project
 * ShuffleSpot.kt is part of Auxio.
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

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.PixelField
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.isRetro

/**
 * The spot right above one key that songs get shuffled by. It is only there while the key is held
 * or parked in it, the size of that key, and drawn by the key itself so it takes no room in the
 * panel. A parked key adds its songs shuffled, anywhere else it adds them in order.
 */
class ShuffleSpot(private val button: FeatherButton) {
    private val __dp: Float = button.resources.displayMetrics.density
    private val __gap: Float = 4 * __dp
    private val __well: Drawable =
        if (button.context.isRetro) PixelField(button.context) else softWell()
    private val __label: String = button.context.getString(R.string.lbl_sel_shuffle)
    private val __paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize =
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    12f,
                    button.resources.displayMetrics,
                )
            textAlign = Paint.Align.CENTER
            typeface = button.typeface
        }
    private var __held = false
    private var __hot = false
    private var __catcher: View? = null
    private val __follow = ViewTreeObserver.OnPreDrawListener {
        followButton()
        true
    }

    var parked = false
        private set

    init {
        button.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = syncCatcher()

                override fun onViewDetachedFromWindow(v: View) = dropCatcher()
            },
        )
        // Rotation or a font change moves the spot, a parked key follows it
        button.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (parked && !__held) button.translationY = travel()
        }
    }

    /** How far up the key has to slide to sit in the spot, negative. */
    fun travel(): Float = -(button.height + __gap)

    fun setHeld(held: Boolean) {
        __held = held
        redraw()
    }

    fun setHot(hot: Boolean) {
        if (hot == __hot) return
        __hot = hot
        redraw()
    }

    fun setParked(parked: Boolean) {
        this.parked = parked
        syncCatcher()
        redraw()
    }

    // The key calls this before its own drawing, so the key itself lands on top
    fun draw(canvas: Canvas) {
        if (!__held && !parked) return
        val w: Int = button.width
        val h: Int = button.height
        // The key is moved by its translation, the spot stays where it is
        canvas.withSave {
            translate(0f, -h - __gap - button.translationY)
            __well.setBounds(0, 0, w, h)
            __well.setState(if (__hot) intArrayOf(android.R.attr.state_focused) else intArrayOf())
            __well.draw(canvas)
            // A parked key covers the text
            if (parked) return@withSave
            __paint.color =
                if (__hot) MaterialColors.getColor(button, androidx.appcompat.R.attr.colorPrimary)
                else
                    ColorUtils.setAlphaComponent(
                        MaterialColors.getColor(
                            button,
                            com.google.android.material.R.attr.colorOnSurface,
                        ),
                        0xA0,
                    )
            drawText(__label, w / 2f, h / 2f - (__paint.ascent() + __paint.descent()) / 2f, __paint)
        }
    }

    // It is drawn outside the key's own bounds, so that area needs a redraw too
    private fun redraw() {
        button.invalidate()
        (button.rootView as? ViewGroup)?.invalidate()
    }

    // A parked key is above its row, touches there never reach it, so this passes them on
    private fun syncCatcher() {
        val root: ViewGroup? = button.rootView as? ViewGroup
        if (!parked || !button.isAttachedToWindow || root == null) return dropCatcher()
        if (__catcher != null) return
        val catcher = Catcher(button)
        root.addView(catcher, FrameLayout.LayoutParams(button.width, button.height))
        __catcher = catcher
        button.viewTreeObserver.addOnPreDrawListener(__follow)
        followButton()
    }

    private fun dropCatcher() {
        val catcher: View = __catcher ?: return
        __catcher = null
        if (button.viewTreeObserver.isAlive)
            button.viewTreeObserver.removeOnPreDrawListener(__follow)
        (catcher.parent as? ViewGroup)?.removeView(catcher)
    }

    private fun followButton() {
        val catcher: View = __catcher ?: return
        val parent: View = catcher.parent as? View ?: return
        val key = IntArray(2)
        val root = IntArray(2)
        button.getLocationOnScreen(key)
        parent.getLocationOnScreen(root)
        catcher.translationX = (key[0] - root[0]).toFloat()
        catcher.translationY = (key[1] - root[1]).toFloat()
        catcher.visibility = if (button.isShown) View.VISIBLE else View.GONE
    }

    private fun softWell(): StateListDrawable {
        val onSurface: Int =
            MaterialColors.getColor(button, com.google.android.material.R.attr.colorOnSurface)
        val accent: Int = MaterialColors.getColor(button, androidx.appcompat.R.attr.colorPrimary)
        fun well(stroke: Int) =
            GradientDrawable().apply {
                cornerRadius = 12 * __dp
                setColor(ColorUtils.setAlphaComponent(onSurface, 0x14))
                setStroke((1.5f * __dp).toInt(), stroke, 6 * __dp, 4 * __dp)
            }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), well(accent))
            addState(intArrayOf(), well(ColorUtils.setAlphaComponent(onSurface, 0x55)))
        }
    }

    private class Catcher(private val button: View) : View(button.context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val at = IntArray(2)
            button.getLocationOnScreen(at)
            val forward: MotionEvent = MotionEvent.obtain(event)
            forward.offsetLocation(event.rawX - event.x - at[0], event.rawY - event.y - at[1])
            button.dispatchTouchEvent(forward)
            forward.recycle()
            return true
        }
    }
}

/**
 * Tapping works as usual. Dragging slides the key up into its shuffle spot or back down, letting go
 * past halfway parks it there. [onPressed] says if it was parked, so the songs should be shuffled.
 */
@SuppressLint("ClickableViewAccessibility")
fun FeatherButton.parkInShuffleZone(onPressed: (shuffled: Boolean) -> Unit) {
    holdsTouch = true
    val spot = ShuffleSpot(this)
    shuffleSpot = spot
    setOnClickListener { onPressed(spot.parked) }
    val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    var downY = 0f
    var startShift = 0f
    var dragging = false
    var armed = false

    fun settle(view: View) {
        val travel: Float = spot.travel()
        val park: Boolean = view.translationY / travel >= 0.5f
        val changed: Boolean = park != spot.parked
        spot.setParked(park)
        spot.setHot(false)
        if (changed) RetroSfx.tapped(view)
        view
            .animate()
            .translationY(if (park) travel else 0f)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator())
    }

    setOnTouchListener { view, event ->
        if (!view.isEnabled) return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                view.animate().cancel()
                // The touch listener eats the events, so the key has to be pushed in by hand
                view.isPressed = true
                downY = event.rawY
                startShift = view.translationY
                dragging = false
                armed = false
                spot.setHeld(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val shift: Float = event.rawY - downY
                if (!dragging && abs(shift) < slop) return@setOnTouchListener true
                dragging = true
                val travel: Float = spot.travel()
                view.translationY = (startShift + shift).coerceIn(travel, 0f)
                val past: Boolean = view.translationY / travel >= 0.5f
                if (past != armed) {
                    armed = past
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    spot.setHot(past)
                }
            }
            MotionEvent.ACTION_UP -> {
                view.isPressed = false
                if (dragging) settle(view)
                else {
                    // Letting go off to the side does nothing
                    val inside: Boolean =
                        event.x >= -slop &&
                            event.x <= view.width + slop &&
                            event.y >= -slop &&
                            event.y <= view.height + slop
                    if (inside) {
                        RetroSfx.tapped(view)
                        view.performClick()
                    }
                }
                spot.setHeld(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                if (dragging) settle(view)
                spot.setHeld(false)
            }
        }
        true
    }
}

fun <T> List<T>.orShuffled(shuffled: Boolean): List<T> = if (shuffled) shuffled() else this
