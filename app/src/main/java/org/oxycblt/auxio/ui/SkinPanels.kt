/*
 * Copyright (c) 2026 Auxio Project
 * SkinPanels.kt is part of Auxio.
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

import android.app.Dialog
import android.content.Context
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.Window
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.acrylic.AcrylicDrawable
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelDress

// Soft line so an acrylic panel doesn't melt into the blobs behind the dim
const val ACRYLIC_EDGE: Int = 0x24FFFFFF

/**
 * [inner] cut to a rounded box, only the top corners with [topOnly], or the button squircle with
 * [squircle], plus a thin [edge] line.
 */
class CutDrawable(
    private val inner: Drawable,
    private val radius: Float,
    private val topOnly: Boolean = false,
    edge: Int = 0,
    private val squircle: Boolean = false,
) : Drawable(), Drawable.Callback {
    private val shape = Path()
    private val edgePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = Resources.getSystem().displayMetrics.density
            color = edge
        }

    init {
        inner.callback = this
    }

    override fun onBoundsChange(bounds: Rect) {
        inner.bounds = bounds
        shape.rewind()
        if (squircle) return shape.addSquircle(RectF(bounds))
        val bottom: Float = if (topOnly) 0f else radius
        shape.addRoundRect(
            RectF(bounds),
            floatArrayOf(radius, radius, radius, radius, bottom, bottom, bottom, bottom),
            Path.Direction.CW,
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(shape)
        inner.draw(canvas)
        canvas.restore()
        if (edgePaint.color != 0) canvas.drawPath(shape, edgePaint)
    }

    @Suppress("DEPRECATION")
    override fun getOutline(outline: Outline) {
        if (squircle) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) outline.setPath(shape)
            else outline.setConvexPath(shape)
            return
        }
        val bounds: Rect = bounds
        // Pushed past the bottom so only the top corners round
        val extra: Int = if (topOnly) radius.toInt() else 0
        outline.setRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom + extra, radius)
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun invalidateDrawable(who: Drawable) = invalidateSelf()

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) =
        scheduleSelf(what, `when`)

    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
}

/** The skin's own panel for things that pop up, null in skins that keep Material's. */
fun Context.skinPanel(
    radius: Float,
    topOnly: Boolean = false,
    squircle: Boolean = false,
): Drawable? =
    when {
        isGlass ->
            CutDrawable(GlassDrawable(GlassTint.PLAYER), radius, topOnly, GlassTint.RIM, squircle)
        isAcrylic -> CutDrawable(AcrylicDrawable(), radius, topOnly, ACRYLIC_EDGE, squircle)
        else -> null
    }

/** Dresses a dialog, or with [sheet] its bottom sheet, in the skin's panel. */
fun Dialog.skinDress(sheet: Boolean = false) {
    if (context.isRetro) return pixelDress(sheet)
    val window: Window = window ?: return
    val value = TypedValue()
    context.theme.resolveAttribute(R.attr.flamingoSheetCornerSize, value, true)
    val radius: Float = value.getDimension(context.resources.displayMetrics)
    val panel: Drawable = context.skinPanel(radius, topOnly = sheet) ?: return
    if (!sheet) {
        // Same insets Material gives its own dialog background
        val dp: Float = context.resources.displayMetrics.density
        val side: Int = (24 * dp).toInt()
        val ends: Int = (80 * dp).toInt()
        window.setBackgroundDrawable(InsetDrawable(panel, side, ends, side, ends))
        return
    }
    val decor: View = window.decorView
    decor.viewTreeObserver.addOnGlobalLayoutListener {
        // The sheet puts its own background on at first layout
        val body: View =
            decor.findViewById(com.google.android.material.R.id.design_bottom_sheet)
                ?: return@addOnGlobalLayoutListener
        if (body.background !== panel) body.background = panel
    }
}
