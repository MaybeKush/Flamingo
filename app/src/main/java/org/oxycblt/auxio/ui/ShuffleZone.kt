/*
 * Copyright (c) 2026 Auxio Project
 * ShuffleZone.kt is part of Auxio.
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
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.PixelField
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.isRetro

/**
 * Parking spot for the queue buttons. A button parked here adds its songs shuffled, anywhere else
 * it adds them in order. Buttons slide straight up to it and straight back, nothing in between is a
 * free drag.
 */
class ShuffleZone @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {
    private val __label = AppCompatTextView(context)
    private val __parked = mutableSetOf<View>()
    private var __hot = false
    private var __grab: View? = null

    init {
        val dp: Float = resources.displayMetrics.density
        minimumHeight = (56 * dp).toInt()
        __label.apply {
            setText(R.string.lbl_sel_shuffled)
            textSize = 12f
            gravity = Gravity.CENTER
        }
        addView(
            __label,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        background = if (context.isRetro) PixelField(context) else softWell(context)
        paintLabel()
    }

    override fun onCreateDrawableState(extraSpace: Int): IntArray {
        if (!__hot) return super.onCreateDrawableState(extraSpace)
        val state: IntArray = super.onCreateDrawableState(extraSpace + 1)
        mergeDrawableStates(state, intArrayOf(android.R.attr.state_focused))
        return state
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!changed || __parked.isEmpty()) return
        // The panel can move under a parked button (rotation, keyboard), keep it inside. Its row
        // is laid out after this
        post { __parked.forEach { it.translationY = travelOf(it) } }
    }

    /** Parked buttons are outside their row, so the touches that land on them come here. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            __grab = __parked.firstOrNull { it.isShown && it.holds(event.rawX, event.rawY) }
        }
        val grab: View = __grab ?: return false
        val at = IntArray(2)
        grab.getLocationOnScreen(at)
        val forward: MotionEvent = MotionEvent.obtain(event)
        forward.offsetLocation(event.rawX - event.x - at[0], event.rawY - event.y - at[1])
        grab.dispatchTouchEvent(forward)
        forward.recycle()
        if (
            event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
        )
            __grab = null
        return true
    }

    fun isParked(button: View): Boolean = button in __parked

    /** How far up the button's resting spot is from the middle of this zone, 0 or less. */
    fun travelOf(button: View): Float {
        val zone = IntArray(2)
        val key = IntArray(2)
        getLocationOnScreen(zone)
        button.getLocationOnScreen(key)
        val rest: Float = key[1] - button.translationY + button.height / 2f
        return minOf(zone[1] + height / 2f - rest, 0f)
    }

    /** Lets the zone light up while a button is over it. */
    fun setHot(hot: Boolean) {
        if (hot == __hot) return
        __hot = hot
        refreshDrawableState()
        paintLabel()
    }

    fun setParked(button: View, parked: Boolean) {
        if (parked) __parked.add(button) else __parked.remove(button)
        // Parked buttons sit on top of the text
        __label.visibility = if (__parked.isEmpty()) View.VISIBLE else View.INVISIBLE
    }

    private fun paintLabel() {
        val color: Int =
            if (__hot) MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
            else
                ColorUtils.setAlphaComponent(
                    MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorOnSurface,
                    ),
                    0xA0,
                )
        __label.setTextColor(color)
    }

    private fun View.holds(rawX: Float, rawY: Float): Boolean {
        val at = IntArray(2)
        getLocationOnScreen(at)
        return rawX >= at[0] && rawX <= at[0] + width && rawY >= at[1] && rawY <= at[1] + height
    }

    private fun softWell(context: Context): StateListDrawable {
        val dp: Float = resources.displayMetrics.density
        val onSurface: Int =
            MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
        val accent: Int = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
        fun well(stroke: Int) =
            GradientDrawable().apply {
                cornerRadius = 12 * dp
                setColor(ColorUtils.setAlphaComponent(onSurface, 0x14))
                setStroke((1.5f * dp).toInt(), stroke, 6 * dp, 4 * dp)
            }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), well(accent))
            addState(intArrayOf(), well(ColorUtils.setAlphaComponent(onSurface, 0x55)))
        }
    }
}

/**
 * Tapping works as usual. Dragging slides the button up to [zone] or back down, letting go past
 * halfway parks it there. [onPressed] says if it was parked, so the songs should be shuffled.
 */
@SuppressLint("ClickableViewAccessibility")
fun FeatherButton.parkInShuffleZone(zone: ShuffleZone, onPressed: (shuffled: Boolean) -> Unit) {
    holdsTouch = true
    zone.setParked(this, false)
    setOnClickListener { onPressed(zone.isParked(it)) }
    val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    var downY = 0f
    var startShift = 0f
    var travel = 0f
    var dragging = false
    var armed = false

    fun settle(view: View) {
        val park: Boolean = travel < 0f && view.translationY / travel >= 0.5f
        val changed: Boolean = park != zone.isParked(view)
        zone.setParked(view, park)
        zone.setHot(false)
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
                travel = zone.travelOf(view)
                dragging = false
                armed = false
            }
            MotionEvent.ACTION_MOVE -> {
                val shift: Float = event.rawY - downY
                if (!dragging && abs(shift) < slop) return@setOnTouchListener true
                dragging = true
                if (travel >= 0f) return@setOnTouchListener true
                view.translationY = (startShift + shift).coerceIn(travel, 0f)
                val past: Boolean = view.translationY / travel >= 0.5f
                if (past != armed) {
                    armed = past
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    zone.setHot(past)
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
            }
            MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                if (dragging) settle(view)
            }
        }
        true
    }
}

fun <T> List<T>.orShuffled(shuffled: Boolean): List<T> = if (shuffled) shuffled() else this
