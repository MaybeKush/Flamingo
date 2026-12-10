/*
 * Copyright (c) 2026 Auxio Project
 * Morph.kt is part of Auxio.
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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.text.Layout
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.max
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps

const val MORPH_MS = 320L

fun morphInterpolator() = PathInterpolator(0.2f, 0f, 0f, 1f)

// Text is tracked by where its first line starts, gravity moves that around inside the view.
// One line text is laid out far wider than the view, so gravity says where it starts
fun anchorX(view: View): Float {
    if (view !is TextView) return 0f
    val layout: Layout = view.layout ?: return view.totalPaddingLeft.toFloat()
    // scrollX only catches up once the text was drawn, a player that was never open still has 0
    if (layout.width > view.width) {
        val room: Float =
            view.width - view.totalPaddingLeft - view.totalPaddingRight - layout.getLineWidth(0)
        val shift: Float =
            when (
                Gravity.getAbsoluteGravity(view.gravity, view.layoutDirection) and
                    Gravity.HORIZONTAL_GRAVITY_MASK
            ) {
                Gravity.CENTER_HORIZONTAL -> room / 2
                Gravity.RIGHT -> room
                else -> 0f
            }
        return view.totalPaddingLeft + max(shift, 0f)
    }
    return view.totalPaddingLeft + layout.getLineLeft(0) - view.scrollX
}

fun anchorY(view: View): Float = if (view is TextView) view.totalPaddingTop.toFloat() else 0f

/** Slides what stays on screen to its new place, only what comes or goes gets faded. */
fun RecyclerView.morph(change: () -> Unit) {
    if (!isLaidOut || childCount == 0) {
        change()
        return
    }
    // A pinch mid morph starts from where things landed
    (getTag(R.id.tag_morph) as? Animator)?.end()
    val before: Map<PartKey, Shot> = parts().mapValues { (_, view) -> shoot(view) }
    // Its own fades would run on top of these
    val animator: RecyclerView.ItemAnimator? = itemAnimator
    itemAnimator = null
    change()
    doOnPreDraw {
        play(before)
        if (animator != null) itemAnimator = animator
    }
    invalidate()
}

private data class PartKey(val item: Any, val nth: Int, val id: Int)

private class Shot(val spot: Spot, val alpha: Float, val ghost: Drawable?)

private val PARTS =
    listOf(
        R.id.song_album_cover,
        R.id.song_name,
        R.id.song_info,
        R.id.song_extra,
        R.id.song_plays,
        R.id.song_rating,
        R.id.song_side,
        R.id.song_menu,
        R.id.song_drag_handle,
        R.id.parent_image,
        R.id.parent_name,
        R.id.parent_info,
        R.id.parent_menu,
    )

// Keyed by what the row shows, rows get reused for other things when the list changes
private fun RecyclerView.parts(): Map<PartKey, View> {
    val items: FlexibleListAdapter<*, *> = adapter as? FlexibleListAdapter<*, *> ?: return mapOf()
    val seen = HashMap<Any, Int>()
    val found = LinkedHashMap<PartKey, View>()
    for (row in children) {
        val position: Int = getChildAdapterPosition(row)
        if (position < 0 || position >= items.itemCount) continue
        val item: Any = items.getItem(position) ?: continue
        val nth: Int = seen[item] ?: 0
        seen[item] = nth + 1
        val views: List<View> = PARTS.mapNotNull { row.findViewById<View>(it) }
        // Headers and such move as one piece
        if (views.isEmpty()) found[PartKey(item, nth, 0)] = row
        for (view in views) {
            if (view.isVisible && view.width > 0) found[PartKey(item, nth, view.id)] = view
        }
    }
    return found
}

private fun RecyclerView.boundsOf(view: View): Rect {
    val box = Rect(0, 0, view.width, view.height)
    offsetDescendantRectToMyCoords(view, box)
    return box
}

private fun RecyclerView.shoot(view: View): Shot = Shot(spotOf(view), view.alpha, stillOf(view))

// What gets faded out if the view turns out to be gone
private fun RecyclerView.stillOf(view: View): Drawable? {
    val still: Drawable =
        if (view is CoverView) {
            // Covers can be hardware bitmaps, which can't be drawn into a new one
            val picture: Drawable =
                copyPicture((view.getChildAt(0) as? ImageView)?.drawable) ?: return null
            val frame: Drawable? = view.frameCopy()
            if (frame == null) picture else LayerDrawable(arrayOf(picture, frame))
        } else {
            runCatching {
                val bitmap: Bitmap =
                    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                BitmapDrawable(resources, bitmap)
            }
                .getOrNull() ?: return null
        }
    still.bounds = boundsOf(view)
    return still
}

// The real part can't travel, its row clips it as soon as it leaves, so a copy does it on top
private fun RecyclerView.copyOf(view: View, old: Shot): View? {
    if (view is TextView) return textGhost(view)
    if (view is CoverView) {
        val cover: ImageView = coverGhost(view) ?: return null
        val radius: Float = view.cornerPx
        cover.outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        cover.clipToOutline = true
        return cover
    }
    val still: Drawable = old.ghost ?: return null
    return ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        setImageDrawable(still)
    }
}

private fun RecyclerView.play(before: Map<PartKey, Shot>) {
    (getTag(R.id.tag_morph) as? Animator)?.end()
    // Pixel art doesn't fade, things are there or they aren't
    val retro: Boolean = context.isRetro
    val shown: (Float) -> Float = { if (!retro) it else if (it >= 0.5f) 1f else 0f }
    val after: Map<PartKey, View> = parts()
    val frames = mutableListOf<(Float) -> Unit>()
    val resets = mutableListOf<() -> Unit>()

    for ((key, view) in after) {
        val old: Shot? = before[key]
        val alpha: Float = view.alpha
        if (old == null) {
            frames.add { view.alpha = alpha * shown(it) }
            resets.add { view.alpha = alpha }
            continue
        }
        val copy: View = copyOf(view, old) ?: continue
        copy.alpha = old.alpha
        val ghost = Ghost(copy, old.spot, spotOf(view))
        overlay.add(copy)
        view.alpha = 0f
        frames.add { ghost.place(it) }
        resets.add {
            overlay.remove(copy)
            view.alpha = alpha
        }
    }

    for ((key, old) in before) {
        if (key in after) continue
        val still: Drawable = old.ghost ?: continue
        overlay.add(still)
        frames.add { still.alpha = (255 * old.alpha * (1f - shown(it))).toInt() }
        resets.add { overlay.remove(still) }
    }

    frames.forEach { it(0f) }
    val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f)
    animator.duration = MORPH_MS
    animator.interpolator = morphInterpolator()
    animator.pixelSteps(context)
    animator.addUpdateListener { running ->
        val fraction: Float = running.animatedValue as Float
        frames.forEach { it(fraction) }
    }
    animator.addListener(
        object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                resets.forEach { it() }
                setTag(R.id.tag_morph, null)
            }
        },
    )
    setTag(R.id.tag_morph, animator)
    animator.start()
}
