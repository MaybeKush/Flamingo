/*
 * Copyright (c) 2026 Auxio Project
 * PopIn.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.glass

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.view.children
import com.google.android.material.button.MaterialButton
import kotlin.random.Random

private const val MIN_LIFETIME_MS = 250L
private const val MAX_TILT = 55f

// Glass buttons that would just appear grow from nothing instead, each one crooked by its own
// angle and taking its own time. The lenses follow the scale and rotation
fun popIn(buttons: List<View>, delay: Long = 0): ValueAnimator {
    val tilts = FloatArray(buttons.size) { (Random.nextFloat() * 2f - 1f) * MAX_TILT }
    // 0.5s give or take 0.25s
    val lifetimes = LongArray(buttons.size) { MIN_LIFETIME_MS + Random.nextLong(501L) }
    val total: Long = lifetimes.maxOrNull() ?: MIN_LIFETIME_MS
    val apply = { elapsedMs: Float ->
        buttons.forEachIndexed { i, button ->
            val t: Float = (elapsedMs / lifetimes[i]).coerceAtMost(1f)
            button.scaleX = t
            button.scaleY = t
            button.rotation = tilts[i] * (1f - t)
        }
    }
    apply(0f)
    return ValueAnimator.ofFloat(0f, total.toFloat()).apply {
        duration = total
        startDelay = delay
        interpolator = LinearInterpolator()
        addUpdateListener { apply(it.animatedValue as Float) }
        // Cancelling ends it too, so a newer pop starts from clean buttons
        doOnEnd { apply(total.toFloat()) }
        start()
    }
}

/** Every button inside this view, rows and all. */
fun ViewGroup.allButtons(): List<View> =
    children
        .flatMap { if (it is ViewGroup && it !is MaterialButton) it.allButtons() else listOf(it) }
        .filterIsInstance<MaterialButton>()
        .toList()
