/*
 * Copyright (c) 2026 Auxio Project
 * Squircle.kt is part of Auxio.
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

import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.shape.CornerSize
import com.google.android.material.shape.CornerTreatment
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.shape.ShapePath
import kotlin.math.min
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.isRetro
import org.xmlpull.v1.XmlPullParser

// |x/a|^4 + |y/b|^4 = 1 with a and b half the button's size, so every side bulges a little and
// nothing is truly straight. One bezier per corner, its handles reach this far (0.5% off)
private const val HANDLE = 0.919f

// Past 2:1 the curve stops stretching, the rest of the long side is flat
private const val MAX_STRETCH = 2f

/** How far each corner's curve reaches along a side [length] long, next to one [other] long. */
fun squircleReach(length: Float, other: Float): Float = min(length / 2, other / 2 * MAX_STRETCH)

private class SquircleCorner(private val sideways: Boolean) : CornerTreatment() {
    // Drawn as the top left corner, Material turns it for the others
    override fun getCornerPath(
        shapePath: ShapePath,
        angle: Float,
        interpolation: Float,
        bounds: RectF,
        size: CornerSize,
    ) {
        val across: Float = squircleReach(bounds.width(), bounds.height()) * interpolation
        val down: Float = squircleReach(bounds.height(), bounds.width()) * interpolation
        val x: Float = if (sideways) down else across
        val y: Float = if (sideways) across else down
        shapePath.reset(0f, y)
        shapePath.cubicToPoint(0f, y * (1 - HANDLE), x * (1 - HANDLE), 0f, x, 0f)
    }
}

/** The one button shape, see [HANDLE]. Corner sizes don't matter to it, only the bounds. */
val SQUIRCLE: ShapeAppearanceModel =
    ShapeAppearanceModel.builder()
        .setTopLeftCorner(SquircleCorner(false))
        .setTopRightCorner(SquircleCorner(true))
        .setBottomRightCorner(SquircleCorner(false))
        .setBottomLeftCorner(SquircleCorner(true))
        .build()

// Retro keeps its cut corners
fun MaterialButton.squircle() {
    if (!context.isRetro) shapeAppearanceModel = SQUIRCLE
}

fun FloatingActionButton.squircle() {
    if (!context.isRetro) shapeAppearanceModel = SQUIRCLE
}

/** Same shape for drawing by hand. */
fun Path.addSquircle(box: RectF) {
    val x: Float = squircleReach(box.width(), box.height())
    val y: Float = squircleReach(box.height(), box.width())
    val nearX: Float = x * (1 - HANDLE)
    val nearY: Float = y * (1 - HANDLE)
    moveTo(box.left, box.top + y)
    cubicTo(box.left, box.top + nearY, box.left + nearX, box.top, box.left + x, box.top)
    lineTo(box.right - x, box.top)
    cubicTo(box.right - nearX, box.top, box.right, box.top + nearY, box.right, box.top + y)
    lineTo(box.right, box.bottom - y)
    cubicTo(
        box.right,
        box.bottom - nearY,
        box.right - nearX,
        box.bottom,
        box.right - x,
        box.bottom,
    )
    lineTo(box.left + x, box.bottom)
    cubicTo(box.left + nearX, box.bottom, box.left, box.bottom - nearY, box.left, box.bottom - y)
    close()
}

/**
 * For backgrounds of buttons that aren't Material's, named in drawable XML. Keep it in the proguard
 * rules.
 */
class SquircleDrawable : MaterialShapeDrawable(SQUIRCLE) {
    override fun inflate(
        r: Resources,
        parser: XmlPullParser,
        attrs: AttributeSet,
        theme: Resources.Theme?,
    ) {
        super.inflate(r, parser, attrs, theme)
        val values: TypedArray =
            theme?.obtainStyledAttributes(attrs, R.styleable.SquircleDrawable, 0, 0)
                ?: r.obtainAttributes(attrs, R.styleable.SquircleDrawable)
        fillColor = values.getColorStateList(R.styleable.SquircleDrawable_android_color)
        val stroke: Float = values.getDimension(R.styleable.SquircleDrawable_strokeWidth, 0f)
        if (stroke > 0f)
            setStroke(stroke, values.getColorStateList(R.styleable.SquircleDrawable_strokeColor))
        values.recycle()
    }
}
