/*
 * Copyright (c) 2026 Auxio Project
 * AcrylicViews.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.acrylic

import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.button.MaterialButton
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.isSeeThrough

/**
 * Acrylic pages go see-through over the one set of blobs on the activity, Glass puts the blurred
 * wall behind them. Does nothing in other themes.
 */
fun View.applyAcrylicPage() {
    if (context.isAcrylic) background = null
    if (context.isGlass) background = GlassDrawable(GlassTint.PAGE)
}

// Solid app bars would cut a black block out of the blobs
fun AppBarLayout.applyAcrylic() {
    if (!context.isSeeThrough) return
    isLiftOnScroll = false
    background = null
    statusBarForeground = null
}

fun MaterialButton.tint(swatch: Swatch) {
    backgroundTintList = swatch.fillList
    iconTint = swatch.iconList
}

fun TextView.tintPill(swatch: Swatch) {
    backgroundTintList = swatch.fillList
    setTextColor(swatch.content)
    compoundDrawableTintList = swatch.iconList
}

/** Where this view rests inside [root], without slide and hide animations moving it. */
fun View.boundsIn(root: View): RectF {
    var left = 0f
    var top = 0f
    var view: View = this
    while (view !== root) {
        val parent: View = view.parent as? View ?: return windowBoundsIn(root)
        left += view.left - parent.scrollX
        top += view.top - parent.scrollY
        view = parent
    }
    return RectF(left, top, left + width, top + height)
}

// For views that aren't inside root
private fun View.windowBoundsIn(root: View): RectF {
    val at = IntArray(2)
    root.getLocationInWindow(at)
    val rootX: Int = at[0]
    val rootY: Int = at[1]
    getLocationInWindow(at)
    val left: Float = (at[0] - rootX).toFloat()
    val top: Float = (at[1] - rootY).toFloat()
    return RectF(left, top, left + width, top + height)
}

/**
 * The color from [palette] that stands out against what's under the middle of this view. [behind]
 * gets that point in [root]'s coordinates.
 */
fun View.swatchOver(root: View, palette: AcrylicPalette, behind: (Float, Float) -> Int): Swatch {
    val bounds: RectF = boundsIn(root)
    return palette.against(behind(bounds.centerX(), bounds.centerY()))
}

fun ViewGroup.tintButtonsOver(
    root: View,
    palette: AcrylicPalette,
    behind: (Float, Float) -> Int,
) {
    for (button in children.filterIsInstance<MaterialButton>()) {
        button.tint(button.swatchOver(root, palette, behind))
    }
}

/** The nearest parent drawn with the acrylic blobs, and the blobs. */
fun View.acrylicPage(): Pair<View, AcrylicDrawable>? {
    var view: View? = this
    while (view != null) {
        val blobs: AcrylicDrawable? = view.background as? AcrylicDrawable
        if (blobs != null) return view to blobs
        view = view.parent as? View
    }
    return null
}

/**
 * Runs [apply] once [views] have moved, so colors picked by place follow them. Layouts that move
 * nothing (a timer's text changing) are skipped.
 */
fun View.onPlacesChanged(views: () -> List<View>, apply: () -> Unit) {
    var last = 0
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        var places = 1
        for (view in views()) {
            places = places * 31 + view.left
            places = places * 31 + view.top
            places = places * 31 + view.width
            places = places * 31 + view.height
        }
        if (places == last) return@addOnLayoutChangeListener
        last = places
        apply()
    }
}
