/*
 * Copyright (c) 2026 Auxio Project
 * RetroPanels.kt is part of Auxio.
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

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Spinner
import androidx.core.content.ContextCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.slider.Slider
import kotlin.math.max
import kotlin.math.roundToInt
import org.oxycblt.auxio.R

/**
 * Pixel panel behind a dialog, plus physical buttons, chips and sliders in it, ones it adds later
 * included. With [sheet] the bottom sheet view carries the panel instead of the window.
 */
fun Dialog.pixelDress(sheet: Boolean = false) {
    val window: Window = window ?: return
    val dp: Float = context.resources.displayMetrics.density
    // Opening and closing by tap steps at 20 fps, dragging a sheet isn't a window animation
    window.setWindowAnimations(
        if (sheet) R.style.Animation_Flamingo_Retro_Sheet
        else R.style.Animation_Flamingo_Retro_Dialog,
    )
    if (!sheet) {
        // Same insets Material gives its own dialog background
        val side: Int = (24 * dp).toInt()
        val ends: Int = (80 * dp).toInt()
        window.setBackgroundDrawable(InsetDrawable(PixelPanel(context), side, ends, side, ends))
    }
    val decor: View = window.decorView
    decor.viewTreeObserver.addOnGlobalLayoutListener {
        if (sheet) {
            // The sheet puts its own background on at first layout
            val body: View? =
                decor.findViewById(com.google.android.material.R.id.design_bottom_sheet)
            if (body != null && body.background !is PixelPanel)
                body.background = PixelPanel(context)
        }
        decor.pixelateTree()
    }
}

fun View.pixelateTree() {
    when (this) {
        is Chip -> pixelChip()
        is MaterialButton -> pixelKey()
        is Slider -> pixelSlider()
        is Spinner -> pixelSpinner()
    }
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).pixelateTree()
}

/** A raised body, outline and bevel for any Material button, text and icon ones included. */
fun MaterialButton.pixelKey() {
    if (getTag(R.id.tag_pixel) != null) return
    setTag(R.id.tag_pixel, true)
    val dp: Float = resources.displayMetrics.density
    val idle: Int = backgroundTintList?.defaultColor ?: Color.TRANSPARENT
    if (Color.alpha(idle) < 0x40) {
        val white: Int = context.getColor(R.color.retro_white)
        backgroundTintList = ColorStateList.valueOf(context.getColor(R.color.retro_button))
        setTextColor(white)
        iconTint = ColorStateList.valueOf(white)
    }
    strokeColor = ColorStateList.valueOf(context.getColor(R.color.retro_outline))
    strokeWidth = (2 * dp).toInt()
    shapeAppearanceModel =
        ShapeAppearanceModel.builder().setAllCorners(CornerFamily.CUT, 3 * dp).build()
    if (foreground !is PixelBevel) pixelBevel() else pixelToggle()
}

/** Tabs as one strip of keys, the open one stays down with its label in the accent. */
fun BottomNavigationView.pixelStrip() {
    val dp: Float = resources.displayMetrics.density
    labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_LABELED
    isItemActiveIndicatorEnabled = false
    itemRippleColor = ColorStateList.valueOf(Color.TRANSPARENT)
    itemTextColor =
        ColorStateList.valueOf(context.getColor(R.color.retro_white))
            .pinkWhenOn(context.accentColor)
    itemPaddingTop = (8 * dp).toInt()
    itemPaddingBottom = (14 * dp).toInt()
    val side: Int = (4 * dp).toInt()
    setPadding(side, (7 * dp).toInt(), side, paddingBottom)
}

// Every frame, Material rebuilds the tab views and their backgrounds when the tabs change
fun BottomNavigationView.syncPixelStrip() {
    val count: Int = menu.size()
    for (i in 0 until count) {
        val item: MenuItem = menu.getItem(i)
        val tab: ViewGroup = findViewById(item.itemId) ?: continue
        val key: StripKey =
            tab.background as? StripKey ?: StripKey(context).also { tab.background = it }
        key.last = i == count - 1
        // Icon and label ride down with the key face
        val push: Float = if (item.isChecked || tab.isPressed) key.push else 0f
        for (j in 0 until tab.childCount) tab.getChildAt(j).translationY = push
    }
}

// Grey key like the buttons, on stays pushed in with pink text, no checkmark, no ripple
private fun Chip.pixelChip() {
    if (getTag(R.id.tag_pixel) != null) return
    setTag(R.id.tag_pixel, true)
    val dp: Float = resources.displayMetrics.density
    chipBackgroundColor = ColorStateList.valueOf(context.getColor(R.color.retro_button))
    chipStrokeColor = ColorStateList.valueOf(context.getColor(R.color.retro_outline))
    chipStrokeWidth = 2 * dp
    shapeAppearanceModel =
        ShapeAppearanceModel.builder().setAllCorners(CornerFamily.CUT, 3 * dp).build()
    rippleColor = ColorStateList.valueOf(Color.TRANSPARENT)
    isCheckedIconVisible = false
    setTextColor(
        ColorStateList.valueOf(context.getColor(R.color.retro_white))
            .pinkWhenOn(context.accentColor),
    )
    foreground = ChipBevel(this)
}

/** Shine and ledge over a chip's own body, which sits centered in its taller touch area. */
private class ChipBevel(private val chip: Chip) : Drawable() {
    private val __dp: Float = chip.resources.displayMetrics.density
    private val __shading = KeyShading((__dp * 2f).roundToInt().toFloat())
    private val __box = RectF()
    private val __shape = Path()
    private var __sunk = false

    override fun onBoundsChange(bounds: Rect) {
        val stroke: Float = chip.chipStrokeWidth
        val spare: Float = max((bounds.height() - chip.chipMinHeight) / 2f, 0f)
        __box.set(bounds)
        __box.inset(stroke, spare + stroke)
        val cut: Float = max(3 * __dp - stroke / 2, 0f)
        __shape.rewind()
        __shape.addCutRect(__box, cut, cut, cut, cut)
    }

    override fun draw(canvas: Canvas) {
        if (__box.width() < 8 * __dp || __box.height() < 8 * __dp) return
        val cut: Float = max(3 * __dp - chip.chipStrokeWidth / 2, 0f)
        __shading.draw(canvas, __shape, __box, cut, cut, __sunk)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val sunk: Boolean =
            android.R.attr.state_pressed in state || android.R.attr.state_checked in state
        if (sunk == __sunk) return false
        __sunk = sunk
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Drop down as a raised key with a pixel arrow, its list on a pixel panel. */
fun Spinner.pixelSpinner() {
    if (getTag(R.id.tag_pixel) != null) return
    setTag(R.id.tag_pixel, true)
    val dp: Float = resources.displayMetrics.density
    val arrow: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_px_down_24)!!.mutate()
    arrow.setTint(context.getColor(R.color.retro_white))
    background =
        LayerDrawable(arrayOf(PixelKey(context), arrow)).apply {
            setLayerGravity(1, Gravity.END or Gravity.CENTER_VERTICAL)
            setLayerSize(1, (20 * dp).toInt(), (20 * dp).toInt())
            setLayerInsetEnd(1, (10 * dp).toInt())
        }
    setPaddingRelative((12 * dp).toInt(), (8 * dp).toInt(), (36 * dp).toInt(), (8 * dp).toInt())
    setPopupBackgroundDrawable(PixelPanel(context))
}

// No halo growing around the thumb, outlined thumb, pink fill on a dark track
private fun Slider.pixelSlider() {
    if (getTag(R.id.tag_pixel) != null) return
    setTag(R.id.tag_pixel, true)
    val dp: Float = resources.displayMetrics.density
    haloRadius = 0
    thumbTintList = ColorStateList.valueOf(context.getColor(R.color.retro_white))
    thumbStrokeColor = ColorStateList.valueOf(context.getColor(R.color.retro_outline))
    thumbStrokeWidth = 2 * dp
    trackActiveTintList = ColorStateList.valueOf(context.accentColor)
    trackInactiveTintList = ColorStateList.valueOf(context.getColor(R.color.retro_outline))
}
