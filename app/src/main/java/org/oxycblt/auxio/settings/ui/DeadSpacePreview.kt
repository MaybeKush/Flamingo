/*
 * Copyright (c) 2026 Auxio Project
 * DeadSpacePreview.kt is part of Auxio.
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
 
package org.oxycblt.auxio.settings.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.google.android.material.color.MaterialColors

/** A tiny phone outline that shades the edge dead space at its real size relative to the screen. */
class DeadSpacePreview(context: Context) : View(context) {
    private val density: Float = resources.displayMetrics.density
    private val __outline =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density * 2f
            color =
                MaterialColors.getColor(this@DeadSpacePreview, android.R.attr.textColorSecondary)
        }
    private val __zone =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color =
                MaterialColors.getColor(
                    this@DeadSpacePreview,
                    androidx.appcompat.R.attr.colorPrimary,
                )
            alpha = 150
        }
    private val __phone = RectF()
    private val __clip = android.graphics.Path()

    // How wide a typical phone is in dp, so the shaded strips scale the way they will on screen
    private val phoneWidthDp = 411f

    var deadSpaceDp: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((130 * density).toInt(), (260 * density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val inset: Float = __outline.strokeWidth
        __phone.set(inset, inset, width - inset, height - inset)
        val corner: Float = density * 14f
        val strip: Float = deadSpaceDp / phoneWidthDp * __phone.width()
        canvas.save()
        __clip.reset()
        __clip.addRoundRect(__phone, corner, corner, android.graphics.Path.Direction.CW)
        canvas.clipPath(__clip)
        canvas.drawRect(__phone.left, __phone.top, __phone.left + strip, __phone.bottom, __zone)
        canvas.drawRect(__phone.right - strip, __phone.top, __phone.right, __phone.bottom, __zone)
        canvas.drawRect(__phone.left, __phone.bottom - strip, __phone.right, __phone.bottom, __zone)
        canvas.restore()
        canvas.drawRoundRect(__phone, corner, corner, __outline)
    }
}
