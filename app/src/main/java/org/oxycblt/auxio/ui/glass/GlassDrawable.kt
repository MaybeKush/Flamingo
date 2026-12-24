/*
 * Copyright (c) 2026 Auxio Project
 * GlassDrawable.kt is part of Auxio.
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
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import org.oxycblt.auxio.ui.acrylic.acrylicGrain

/**
 * A pane showing its piece of the blurred wall. Not a live blur, it never looks at what's actually
 * behind it.
 *
 * @param tint Laid over the wall
 * @param corner Radius of the top corners
 * @param rim Whether to draw the light edge
 * @param fade Whether it fades in from the top, for covers to melt into
 * @param anchorBottom For bars at the bottom of the screen, which show the bottom of the wall
 */
class GlassDrawable(
    tint: Int,
    private val corner: Float = 0f,
    private val rim: Boolean = false,
    private val fade: Boolean = false,
    private val anchorBottom: Boolean = false,
) : Drawable() {
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            // Tints the wall in the same pass, and keeps the fade's transparency
            colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_ATOP)
        }
    private val rimPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = Resources.getSystem().displayMetrics.density
            color = GlassTint.RIM
        }
    private val grainPaint =
        Paint().apply {
            shader = BitmapShader(acrylicGrain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    private val shape = Path()
    private val matrix = Matrix()
    private var __offset = 0
    private var __frame = 0
    private var __artAlpha = 255

    var shade: Int = tint
        set(value) {
            if (field == value) return
            field = value
            paint.colorFilter = PorterDuffColorFilter(value, PorterDuff.Mode.SRC_ATOP)
            invalidateSelf()
        }

    /** Art of its own, instead of the shared wall. */
    var art: Bitmap? = null
        set(value) {
            if (field === value) return
            val first: Boolean = field == null
            field = value
            if (!first) return invalidateSelf()
            __artAlpha = 0
            ValueAnimator.ofInt(0, 255).apply {
                duration = 350
                addUpdateListener {
                    __artAlpha = it.animatedValue as Int
                    invalidateSelf()
                }
                start()
            }
        }

    init {
        GlassWall.watch(this)
    }

    /** For a pane that's only part of a bigger one, so both line up. */
    fun place(offset: Int, frame: Int) {
        if (offset == __offset && frame == __frame) return
        __offset = offset
        __frame = frame
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        shape.rewind()
        shape.addRoundRect(
            RectF(bounds),
            floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f),
            Path.Direction.CW,
        )
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val own: Bitmap? = art
        if (own == null || __artAlpha < 255) {
            GlassWall.previous?.let { drawWall(canvas, it, 255) }
            drawWall(canvas, GlassWall.art, (GlassWall.progress * 255).toInt())
        }
        if (own != null) drawWall(canvas, own, __artAlpha)
        if (!fade) canvas.drawPath(shape, grainPaint)
        if (rim) canvas.drawPath(shape, rimPaint)
    }

    private fun drawWall(canvas: Canvas, wall: Bitmap, alpha: Int) {
        val bounds: Rect = bounds
        val screen: Int = Resources.getSystem().displayMetrics.heightPixels
        val height: Int =
            when {
                anchorBottom -> screen
                __frame > 0 -> __frame
                else -> bounds.height()
            }
        val top: Int = if (anchorBottom) bounds.bottom - height else bounds.top - __offset
        matrix.setScale(bounds.width() / wall.width.toFloat(), height / wall.height.toFloat())
        matrix.postTranslate(bounds.left.toFloat(), top.toFloat())
        val picture =
            BitmapShader(wall, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(matrix)
                // The paint's filtering gets lost inside the fade's ComposeShader, leaving streaks
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        paint.shader =
            if (!fade) picture
            else
                ComposeShader(
                    picture,
                    LinearGradient(
                        0f,
                        bounds.top.toFloat(),
                        0f,
                        bounds.bottom.toFloat(),
                        intArrayOf(0x00FFFFFF, 0x38FFFFFF, 0xB0FFFFFF.toInt(), -1),
                        null,
                        Shader.TileMode.CLAMP,
                    ),
                    PorterDuff.Mode.DST_IN,
                )
        paint.alpha = alpha
        canvas.drawPath(shape, paint)
    }

    override fun getOutline(outline: Outline) {
        if (corner <= 0f) return super.getOutline(outline)
        val bounds: Rect = bounds
        outline.setRoundRect(
            bounds.left,
            bounds.top,
            bounds.right,
            bounds.bottom + corner.toInt(),
            corner,
        )
    }

    // Nothing fades these, they fade their views instead
    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
