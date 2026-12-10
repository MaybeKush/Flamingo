/*
 * Copyright (c) 2026 Auxio Project
 * Flight.kt is part of Auxio.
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
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.animation.doOnEnd
import coil3.transition.CrossfadeDrawable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.ui.retro.PIXEL_PAGE_MS
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelPageCurve
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.musikr.Music

/** Where a cover, or the start of a line of text, sits inside some root view. */
class Spot(val x: Float, val y: Float, val width: Float, val height: Float, val textSize: Float)

fun ViewGroup.spotOf(view: View): Spot {
    val box = Rect(0, 0, view.width, view.height)
    offsetDescendantRectToMyCoords(view, box)
    return Spot(
        box.left + anchorX(view),
        box.top + anchorY(view),
        view.width - anchorX(view),
        view.height.toFloat(),
        (view as? TextView)?.textSize ?: 0f,
    )
}

/** A copy of a cover or a line of text that can sit anywhere between two spots. */
class Ghost(val view: View, private val from: Spot, private val to: Spot) {
    init {
        (view as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_PX, to.textSize)
    }

    fun place(fraction: Float) {
        var width: Float = mix(from.width, to.width, fraction)
        var scale = 1f
        var heightSpec: Int = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        if (view is TextView) {
            // Made at the end size and scaled, resizing text every frame stutters
            scale = mix(from.textSize, to.textSize, fraction) / to.textSize
            width /= scale
        } else {
            heightSpec =
                MeasureSpec.makeMeasureSpec(
                    mix(from.height, to.height, fraction).toInt(),
                    MeasureSpec.EXACTLY,
                )
        }
        view.measure(MeasureSpec.makeMeasureSpec(width.toInt(), MeasureSpec.EXACTLY), heightSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        view.pivotX = 0f
        view.pivotY = 0f
        view.scaleX = scale
        view.scaleY = scale
        view.translationX = mix(from.x, to.x, fraction)
        view.translationY = mix(from.y, to.y, fraction)
    }

    private fun mix(a: Float, b: Float, fraction: Float) = a + (b - a) * fraction
}

// Freshly loaded covers stay wrapped in Coil's crossfade, which can't be copied itself
fun copyPicture(drawable: Drawable?): Drawable? {
    val picture: Drawable? = if (drawable is CrossfadeDrawable) drawable.end else drawable
    return picture?.constantState?.newDrawable()?.mutate()
}

/** Null when there's no picture that can be copied, like on a placeholder. */
fun coverGhost(source: View): ImageView? {
    val image: ImageView =
        (source as? ImageView)
            ?: ((source as? ViewGroup)?.getChildAt(0) as? ImageView)
            ?: return null
    val copy: Drawable = copyPicture(image.drawable) ?: return null
    return ImageView(source.context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setImageDrawable(copy)
        // Retro's outline goes along
        foreground = (source as? CoverView)?.frameCopy()
    }
}

fun textGhost(source: TextView): TextView =
    TextView(source.context).apply {
        text = source.text.toString()
        typeface = source.typeface
        setTextColor(source.currentTextColor)
        includeFontPadding = source.includeFontPadding
        letterSpacing = source.letterSpacing
        // Retro's pixel drop shadow
        setShadowLayer(source.shadowRadius, source.shadowDx, source.shadowDy, source.shadowColor)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

/** The row a page was opened from, so its cover and name can travel to the header and back. */
class HeroSource(
    val uid: Music.UID,
    val cover: ImageView?,
    val coverSpot: Spot,
    val name: TextView,
    val nameSpot: Spot,
)

fun heroFrom(uid: Music.UID, row: View): HeroSource? {
    val root: ViewGroup = row.rootView.findViewById(android.R.id.content) ?: return null
    val cover: View = row.findViewById(R.id.parent_image) ?: return null
    val name: TextView = row.findViewById(R.id.parent_name) ?: return null
    return HeroSource(
        uid,
        coverGhost(cover),
        root.spotOf(cover),
        textGhost(name),
        root.spotOf(name),
    )
}

// The real views stay hidden until the copies land
fun ViewGroup.fly(ghosts: List<Ghost>, hidden: List<View>) {
    ghosts.forEach {
        overlay.add(it.view)
        it.place(0f)
    }
    hidden.forEach {
        it.animate().cancel()
        it.alpha = 0f
    }
    val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f)
    val retro: Boolean = context.isRetro
    animator.duration = if (retro) PIXEL_PAGE_MS else MORPH_MS
    animator.interpolator = if (retro) pixelPageCurve() else morphInterpolator()
    animator.pixelSteps(context)
    animator.addUpdateListener { running ->
        ghosts.forEach { it.place(running.animatedValue as Float) }
    }
    animator.doOnEnd {
        ghosts.forEach { overlay.remove(it.view) }
        hidden.forEach { it.alpha = 1f }
    }
    animator.start()
}
