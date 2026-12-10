/*
 * Copyright (c) 2026 Auxio Project
 * PixelMotion.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.retro

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewPropertyAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AnimationUtils
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.Visibility
import com.google.android.material.transition.MaterialFadeThrough
import com.google.android.material.transition.MaterialSharedAxis
import kotlin.math.hypot

// 20 fps
private const val FRAME_MS = 1000.0 / 20

/** One beat for everything that steps, so things moving together change on the same frame. */
object PixelBeat {
    private var __origin = 0L
    private var __lastAsked = 0L

    /** When the current 20th of a second started. */
    fun start(now: Long): Long {
        // Nothing was moving, so the beat starts over right here
        if (now - __lastAsked > FRAME_MS * 2) __origin = now
        __lastAsked = now
        // Screen frames can land a hair early
        val beats: Long = ((now - __origin + 2) / FRAME_MS).toLong()
        return __origin + (beats * FRAME_MS).toLong()
    }

    /** How long until the next beat starts. */
    fun untilNext(now: Long): Long = (start(now) + FRAME_MS - now).toLong().coerceAtLeast(1L)
}

/** The setting that keeps touch at 20 fps too: fingers move things in steps, swipes included. */
object TouchFps {
    var on = false
        private set

    private var __prefs: SharedPreferences? = null
    private val __listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == KEY) on = prefs.getBoolean(KEY, true)
    }

    private const val KEY = "flamingo_touch_fps"

    /** [context] must carry the theme. */
    fun setup(context: Context) {
        __prefs?.unregisterOnSharedPreferenceChangeListener(__listener)
        __prefs = null
        on = false
        if (!context.isRetro) return
        val prefs: SharedPreferences =
            PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        on = prefs.getBoolean(KEY, true)
        prefs.registerOnSharedPreferenceChangeListener(__listener)
        __prefs = prefs
    }
}

/**
 * Lets one finger move per beat reach the app, so whatever follows the finger steps at 20 fps. The
 * last one that was held back still goes through at the end of the beat and before a lift.
 */
class TouchStepper {
    private val __handler = Handler(Looper.getMainLooper())
    private var __lastBeat = -1L
    private var __held: MotionEvent? = null
    private var __send: ((MotionEvent) -> Boolean)? = null
    private val __flush = Runnable { sendHeld() }

    fun dispatch(event: MotionEvent, send: (MotionEvent) -> Boolean): Boolean {
        if (!TouchFps.on) return send(event)
        __send = send
        if (event.actionMasked != MotionEvent.ACTION_MOVE) {
            sendHeld()
            __lastBeat = -1L
            return send(event)
        }
        val now: Long = SystemClock.uptimeMillis()
        val beat: Long = PixelBeat.start(now)
        if (beat != __lastBeat) {
            __lastBeat = beat
            drop()
            return send(event)
        }
        __held?.recycle()
        __held = MotionEvent.obtain(event)
        __handler.removeCallbacks(__flush)
        __handler.postDelayed(__flush, (beat + FRAME_MS - now).toLong().coerceAtLeast(1L))
        return true
    }

    private fun sendHeld() {
        val held: MotionEvent = __held ?: return
        drop()
        __send?.invoke(held)
        held.recycle()
    }

    private fun drop() {
        __handler.removeCallbacks(__flush)
        __held = null
    }
}

/** Knows if a finger swipe is what set things off, those stay smooth. */
object SwipeWatch {
    private const val AFTER_LIFT_MS = 250L
    private const val AFTER_TAKEN_MS = 2000L

    private var __downX = 0f
    private var __downY = 0f
    private var __pinching = false
    private var __swiped = false
    private var __until = 0L

    val active: Boolean
        get() = !TouchFps.on && __swiped && SystemClock.uptimeMillis() < __until

    fun watch(event: MotionEvent, slop: Int) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                __downX = event.x
                __downY = event.y
                __pinching = false
                __swiped = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                __pinching = true
                __swiped = false
            }
            MotionEvent.ACTION_MOVE -> checkMoved(event, slop)
            MotionEvent.ACTION_UP -> {
                checkMoved(event, slop)
                __until = SystemClock.uptimeMillis() + AFTER_LIFT_MS
            }
            // The system's back swipe takes the touch away, back only comes once the finger lifts
            MotionEvent.ACTION_CANCEL -> {
                __swiped = !__pinching
                __until = SystemClock.uptimeMillis() + AFTER_TAKEN_MS
            }
        }
    }

    private fun checkMoved(event: MotionEvent, slop: Int) {
        if (__pinching || __swiped) return
        if (hypot(event.x - __downX, event.y - __downY) <= slop) return
        __swiped = true
        __until = Long.MAX_VALUE
    }
}

/** Moves once per beat, like a sprite animation. Smooth when a swipe started it. */
class StepInterpolator(private val base: TimeInterpolator, private val durationMs: Long) :
    Interpolator {
    private var __smooth: Boolean = SwipeWatch.active

    override fun getInterpolation(input: Float): Float {
        // Page transitions keep theirs around, so every run checks again
        if (input <= 0f) __smooth = SwipeWatch.active
        if (__smooth) return base.getInterpolation(input)
        val total: Double = durationMs.toDouble() * speedScale()
        if (input >= 1f || total < FRAME_MS * 1.5) return base.getInterpolation(1f)
        val now: Long = AnimationUtils.currentAnimationTimeMillis()
        val atBeat: Double = input * total - (now - PixelBeat.start(now))
        // Started between two beats, waits for the next one
        if (atBeat < -3) return base.getInterpolation(0f)
        // Already shows where it'll be by the end of the beat, so it moves right away
        val ahead: Float = ((atBeat + FRAME_MS) / total).toFloat()
        return base.getInterpolation(if (ahead > 0.99f) 1f else ahead.coerceAtLeast(0f))
    }

    private fun speedScale(): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ValueAnimator.getDurationScale()
        else 1f
}

/** Call after the duration and interpolator are set. */
fun ValueAnimator.pixelSteps(context: Context): ValueAnimator {
    if (!context.isRetro) return this
    interpolator = StepInterpolator(interpolator ?: AccelerateDecelerateInterpolator(), duration)
    return this
}

/** Call after the duration and interpolator are set. */
fun ViewPropertyAnimator.pixelSteps(context: Context): ViewPropertyAnimator {
    if (!context.isRetro) return this
    return setInterpolator(
        StepInterpolator(interpolator ?: AccelerateDecelerateInterpolator(), duration),
    )
}

/** Lets a spring's updates through once per beat, or all of them when a swipe started it. */
class FrameGate {
    private val __smooth: Boolean = SwipeWatch.active
    private var __last = -1L

    fun pass(): Boolean {
        if (__smooth) return true
        val beat: Long = PixelBeat.start(AnimationUtils.currentAnimationTimeMillis())
        if (beat == __last) return false
        __last = beat
        return true
    }
}

/** List changes at 20 fps: rows pop in and out instead of fading, moves step. */
class PixelItemAnimator : DefaultItemAnimator() {
    override fun animateRemove(holder: RecyclerView.ViewHolder): Boolean =
        super.animateRemove(holder).also { step(holder, removeDuration) }

    override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean =
        super.animateAdd(holder).also { step(holder, addDuration) }

    override fun animateMove(
        holder: RecyclerView.ViewHolder,
        fromX: Int,
        fromY: Int,
        toX: Int,
        toY: Int,
    ): Boolean =
        super.animateMove(holder, fromX, fromY, toX, toY).also { step(holder, moveDuration) }

    // Picked up by the animation the base class starts later
    private fun step(holder: RecyclerView.ViewHolder, durationMs: Long) {
        holder.itemView
            .animate()
            .setInterpolator(StepInterpolator(AccelerateDecelerateInterpolator(), durationMs))
    }
}

// 8 steps at 20 fps. The flying cover and title use the same, or they drift apart from the page
const val PIXEL_PAGE_MS = 417L

// Even steps, the usual curve does nearly all of its moving in the first one
fun pixelPageCurve() = PathInterpolator(0.4f, 0f, 0.6f, 1f)

/** Page transitions in pixel art: moves and scales only, no fade, 20 fps. */
fun MaterialSharedAxis.pixelSteps(context: Context): MaterialSharedAxis {
    if (!context.isRetro) return this
    setSecondaryAnimatorProvider(null)
    setDuration(PIXEL_PAGE_MS)
    setInterpolator(StepInterpolator(pixelPageCurve(), PIXEL_PAGE_MS))
    return this
}

/** Fade through is nothing but a fade, so pixel art zooms instead. */
fun pixelFadeThrough(context: Context, forward: Boolean = true): Visibility =
    if (context.isRetro) MaterialSharedAxis(MaterialSharedAxis.Z, forward).pixelSteps(context)
    else MaterialFadeThrough()
