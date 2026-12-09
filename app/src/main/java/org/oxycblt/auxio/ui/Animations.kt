/*
 * Copyright (c) 2024 Auxio Project
 * Animations.kt is part of Auxio.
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

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes
import androidx.core.view.isInvisible
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import com.google.android.material.R as MR
import com.google.android.material.motion.MotionUtils
import com.google.android.material.shape.MaterialShapeDrawable
import org.oxycblt.auxio.ui.retro.FrameGate
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.util.scale

private const val MIN_VISIBLE_CHANGE_DRAWABLE_ALPHA = 1f

/** Fades the view in from nothing, for things that appear all at once. */
fun View.fadeIn(delayMs: Long = 0L) {
    // Pixel art doesn't fade
    if (context.isRetro) {
        animate().cancel()
        alpha = 1f
        return
    }
    alpha = 0f
    animate()
        .alpha(1f)
        .setStartDelay(delayMs)
        .setDuration(260)
        .setInterpolator(DecelerateInterpolator())
        .start()
}

class Spatial private constructor(@AttrRes val attr: Int, val defaultStyle: Int) {
    private fun resolve(context: Context) =
        MotionUtils.resolveThemeSpringForce(context, attr, defaultStyle)

    fun scale(view: View, to: Float, jumpOnCancellation: Boolean = false): SpringAnimation {
        val from = view.scale
        val springForce = resolve(view.context)
        return SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce
            setStartValue(from)
            setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE)
            // 12 fps in retro
            val gate: FrameGate? = if (view.context.isRetro) FrameGate() else null
            addUpdateListener { _, value, _ ->
                if (gate?.pass() == false) return@addUpdateListener
                view.scale = value
            }
            addEndListener { _, canceled, value, _ ->
                view.scale = if (!canceled || jumpOnCancellation) to else value
            }
            animateToFinalPosition(to)
        }
    }

    fun translateX(view: View, to: Float, jumpOnCancellation: Boolean = false): SpringAnimation {
        val from = view.translationX
        val springForce = resolve(view.context)
        return SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce
            setStartValue(from)
            setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS)
            // 12 fps in retro
            val gate: FrameGate? = if (view.context.isRetro) FrameGate() else null
            addUpdateListener { _, value, _ ->
                if (gate?.pass() == false) return@addUpdateListener
                view.translationX = value
            }
            addEndListener { _, canceled, value, _ ->
                view.translationX = if (!canceled || jumpOnCancellation) to else value
            }
            animateToFinalPosition(to)
        }
    }

    fun translateZ(view: View, to: Float, jumpOnCancellation: Boolean = false): SpringAnimation {
        val from = view.translationZ
        val springForce = resolve(view.context)
        return SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce
            setStartValue(from)
            setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS)
            // 12 fps in retro
            val gate: FrameGate? = if (view.context.isRetro) FrameGate() else null
            addUpdateListener { _, value, _ ->
                if (gate?.pass() == false) return@addUpdateListener
                view.translationZ = value
            }
            addEndListener { _, canceled, value, _ ->
                view.translationZ = if (!canceled || jumpOnCancellation) to else value
            }
            animateToFinalPosition(to)
        }
    }

    fun elevation(
        context: Context,
        drawable: MaterialShapeDrawable,
        to: Float,
        jumpOnCancellation: Boolean = false,
    ): SpringAnimation {
        val from = drawable.elevation
        val springForce = resolve(context)
        return SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce
            setStartValue(from)
            setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS)
            // 12 fps in retro
            val gate: FrameGate? = if (context.isRetro) FrameGate() else null
            addUpdateListener { _, value, _ ->
                if (gate?.pass() == false) return@addUpdateListener
                drawable.elevation = value
            }
            addEndListener { _, canceled, value, _ ->
                drawable.elevation = if (!canceled || jumpOnCancellation) to else value
            }
            animateToFinalPosition(to)
        }
    }

    fun corners(
        context: Context,
        drawable: MaterialShapeDrawable,
        to: Float,
        jumpOnCancellation: Boolean = false,
    ): SpringAnimation {
        val from = drawable.topRightCornerResolvedSize
        val springForce = resolve(context)
        return SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce
            setStartValue(from)
            setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS)
            // 12 fps in retro
            val gate: FrameGate? = if (context.isRetro) FrameGate() else null
            addUpdateListener { _, value, _ ->
                if (gate?.pass() == false) return@addUpdateListener
                drawable.setCornerSize(value)
            }
            addEndListener { _, canceled, value, _ ->
                drawable.setCornerSize(if (!canceled || jumpOnCancellation) to else value)
            }
            animateToFinalPosition(to)
        }
    }

    @SuppressLint("PrivateResource")
    companion object {
        val FAST =
            Spatial(
                MR.attr.motionSpringFastSpatial,
                MR.style.Motion_Material3_Spring_Standard_Fast_Spatial,
            )
        val DEFAULT =
            Spatial(
                MR.attr.motionSpringDefaultSpatial,
                MR.style.Motion_Material3_Spring_Standard_Default_Spatial,
            )
        //        val SLOW =
        //            Spatial(
        //                MR.attr.motionSpringSlowSpatial,
        //                MR.style.Motion_Material3_Spring_Standard_Slow_Spatial,
        //            )
    }
}

class Effect private constructor(@AttrRes val attr: Int, @StyleRes val defaultStyle: Int) {
    fun resolve(context: Context) = MotionUtils.resolveThemeSpringForce(context, attr, defaultStyle)

    fun alpha(view: View, to: Float, jumpOnCancellation: Boolean = false): SpringAnimation {
        val from = view.alpha
        val springForce = resolve(view.context)
        // Pixel art doesn't fade, it's there or it isn't
        if (view.context.isRetro) {
            view.alpha = to
            view.isInvisible = to == 0f
            return SpringAnimation(FloatValueHolder(to)).apply { spring = springForce }
        }
        return SpringAnimation(FloatValueHolder(from)).apply {
            spring = springForce
            setStartValue(from)
            setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA)
            addUpdateListener { _, value, _ ->
                view.alpha = value
                view.isInvisible = view.alpha == 0f
            }
            addEndListener { _, canceled, value, _ ->
                view.alpha = if (!canceled || jumpOnCancellation) to else value
                view.isInvisible = view.alpha == 0f
            }
            animateToFinalPosition(to)
        }
    }

    fun alpha(
        context: Context,
        drawable: Drawable,
        to: Int,
        jumpOnCancellation: Boolean = false,
    ): SpringAnimation {
        val from = drawable.alpha
        val springForce = resolve(context)
        if (context.isRetro) {
            drawable.alpha = to
            return SpringAnimation(FloatValueHolder(to.toFloat())).apply { spring = springForce }
        }
        return SpringAnimation(FloatValueHolder(from.toFloat())).apply {
            spring = springForce
            setStartValue(from.toFloat())
            setMinimumVisibleChange(MIN_VISIBLE_CHANGE_DRAWABLE_ALPHA)
            addUpdateListener { _, value, _ -> drawable.alpha = value.toInt() }
            addEndListener { _, canceled, value, _ ->
                drawable.alpha = (if (!canceled || jumpOnCancellation) to else value).toInt()
            }
            animateToFinalPosition(to.toFloat())
        }
    }

    companion object {
        val DEFAULT =
            Effect(
                MR.attr.motionSpringDefaultEffects,
                MR.style.Motion_Material3_Spring_Standard_Default_Effects,
            )
        //        val SLOW =
        //            Effect(
        //                MR.attr.motionSpringSlowEffects,
        //                MR.style.Motion_Material3_Spring_Standard_Slow_Effects,
        //            )
        val FAST =
            Effect(
                MR.attr.motionSpringFastEffects,
                MR.style.Motion_Material3_Spring_Standard_Fast_Effects,
            )
    }
}

/** Quick side to side wobble, for "nothing to do here". */
fun View.shake() {
    val d: Float = resources.displayMetrics.density
    animate().cancel()
    ObjectAnimator.ofFloat(
            this,
            View.TRANSLATION_X,
            0f,
            -12f * d,
            12f * d,
            -9f * d,
            9f * d,
            -4f * d,
            4f * d,
            0f,
        )
        .apply {
            duration = 420
            pixelSteps(context)
            start()
        }
}
