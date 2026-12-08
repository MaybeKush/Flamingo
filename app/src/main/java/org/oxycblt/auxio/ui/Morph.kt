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
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter

const val MORPH_MS = 320L

fun morphInterpolator() = PathInterpolator(0.2f, 0f, 0f, 1f)

// Text is tracked by where its first line starts, gravity moves that around inside the view
fun anchorX(view: View): Float =
    if (view is TextView) view.totalPaddingLeft + (view.layout?.getLineLeft(0) ?: 0f) else 0f

fun anchorY(view: View): Float = if (view is TextView) view.totalPaddingTop.toFloat() else 0f

/** Slides what stays on screen to its new place, only what comes or goes gets faded. */
fun RecyclerView.morph(change: () -> Unit) {
    if (!isLaidOut || childCount == 0) {
        change()
        return
    }
    val before: Map<PartKey, Shot> = parts().mapValues { (_, view) -> shoot(view) }
    (getTag(R.id.tag_morph) as? Animator)?.end()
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

private class Shot(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val textSize: Float,
    val alpha: Float,
    val ghost: Drawable?,
)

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

private fun RecyclerView.shoot(view: View): Shot {
    val box: Rect = boundsOf(view)
    return Shot(
        box.left + anchorX(view) + view.translationX,
        box.top + anchorY(view) + view.translationY,
        view.width * view.scaleX,
        view.height * view.scaleY,
        if (view is TextView) view.textSize * view.scaleX else 0f,
        view.alpha,
        stillOf(view),
    )
}

// What gets faded out if the view turns out to be gone
private fun RecyclerView.stillOf(view: View): Drawable? {
    val still: Drawable =
        if (view is CoverView) {
            // Covers can be hardware bitmaps, which can't be drawn into a new one
            (view.getChildAt(0) as? ImageView)?.drawable?.constantState?.newDrawable()?.mutate()
                ?: return null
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

private fun RecyclerView.play(before: Map<PartKey, Shot>) {
    (getTag(R.id.tag_morph) as? Animator)?.end()
    val after: Map<PartKey, View> = parts()
    val frames = mutableListOf<(Float) -> Unit>()
    val resets = mutableListOf<() -> Unit>()
    val clipping = LinkedHashMap<ViewGroup, Boolean>()

    for ((key, view) in after) {
        val old: Shot? = before[key]
        if (old == null) {
            val alpha: Float = view.alpha
            frames.add { view.alpha = alpha * it }
            resets.add { view.alpha = alpha }
            continue
        }
        val box: Rect = boundsOf(view)
        val moveX: Float = old.x - box.left - anchorX(view)
        val moveY: Float = old.y - box.top - anchorY(view)
        var growX = 1f
        var growY = 1f
        if (view is TextView) {
            growX = old.textSize / view.textSize
            growY = growX
        } else if (view is CoverView) {
            growX = old.width / view.width
            growY = old.height / view.height
        }
        view.pivotX = anchorX(view)
        view.pivotY = anchorY(view)
        frames.add { fraction ->
            val rest: Float = 1f - fraction
            view.translationX = moveX * rest
            view.translationY = moveY * rest
            view.scaleX = 1f + (growX - 1f) * rest
            view.scaleY = 1f + (growY - 1f) * rest
        }
        resets.add {
            view.translationX = 0f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                view.resetPivot()
            } else {
                view.pivotX = view.width / 2f
                view.pivotY = view.height / 2f
            }
        }
        // Parts cross row edges on the way over
        var group: ViewGroup? = view.parent as? ViewGroup
        while (group != null) {
            if (group !in clipping) clipping[group] = group.clipChildren
            group.clipChildren = false
            if (group === this) break
            group = group.parent as? ViewGroup
        }
    }

    for ((key, old) in before) {
        if (key in after) continue
        val still: Drawable = old.ghost ?: continue
        overlay.add(still)
        frames.add { still.alpha = (255 * old.alpha * (1f - it)).toInt() }
        resets.add { overlay.remove(still) }
    }

    frames.forEach { it(0f) }
    val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f)
    animator.duration = MORPH_MS
    animator.interpolator = morphInterpolator()
    animator.addUpdateListener { running ->
        val fraction: Float = running.animatedValue as Float
        frames.forEach { it(fraction) }
    }
    animator.addListener(
        object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                resets.forEach { it() }
                clipping.forEach { (group, clips) -> group.clipChildren = clips }
                setTag(R.id.tag_morph, null)
            }
        },
    )
    setTag(R.id.tag_morph, animator)
    animator.start()
}
