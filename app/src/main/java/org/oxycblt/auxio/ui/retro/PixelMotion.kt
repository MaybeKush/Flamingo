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
import android.view.ViewPropertyAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AnimationUtils
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.Visibility
import com.google.android.material.transition.MaterialFadeThrough
import com.google.android.material.transition.MaterialSharedAxis
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

// 12 fps
const val PIXEL_FRAME_MS = 83L

/** Holds each step for a 12th of a second, like a sprite animation. */
class StepInterpolator(private val base: TimeInterpolator, durationMs: Long) : Interpolator {
    private val __frames: Int = max(1, (durationMs / PIXEL_FRAME_MS.toFloat()).roundToInt())

    override fun getInterpolation(input: Float): Float =
        if (input >= 1f) base.getInterpolation(1f)
        else base.getInterpolation(floor(input * __frames) / __frames)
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

/** Lets a spring's updates through once per 12th of a second. */
class FrameGate {
    private var __last = -1L

    fun pass(): Boolean {
        val now: Long = AnimationUtils.currentAnimationTimeMillis()
        if (__last >= 0 && now - __last < PIXEL_FRAME_MS) return false
        __last = now
        return true
    }
}

/** List changes at 12 fps: rows pop in and out instead of fading, moves step. */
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

private const val PAGE_MS = 300L

/** Page transitions in pixel art: moves and scales only, no fade, 12 fps. */
fun MaterialSharedAxis.pixelSteps(context: Context): MaterialSharedAxis {
    if (!context.isRetro) return this
    setSecondaryAnimatorProvider(null)
    setDuration(PAGE_MS)
    setInterpolator(StepInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f), PAGE_MS))
    return this
}

/** Fade through is nothing but a fade, so pixel art zooms instead. */
fun pixelFadeThrough(context: Context, forward: Boolean = true): Visibility =
    if (context.isRetro) MaterialSharedAxis(MaterialSharedAxis.Z, forward).pixelSteps(context)
    else MaterialFadeThrough()
