/*
 * Copyright (c) 2026 Auxio Project
 * AcrylicDrawable.kt is part of Auxio.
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

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import kotlin.math.hypot
import kotlin.random.Random

// The blobs behind the whole app. There's only one, on the activity, so pages and tabs slide over
// it instead of bringing their own. They stay put, only a song change recolors them
class AcrylicDrawable : Drawable(), AcrylicTheme.Follower {
    // Reshuffled per app start
    private val random = Random(session)

    private class Blob(
        val x: Float,
        val y: Float,
        val radius: Float,
        val hue: Float,
        val alpha: Int,
    ) {
        var from = 0
        var to = 0
        var color = 0
        var shader: RadialGradient? = null
        var shaderRadius = 0f
    }

    private val blobs: List<Blob> =
        listOf(
            blob(0.08f, 0.1f, 0.95f, floatArrayOf(0f), 0x6B),
            blob(1f, 0.38f, 0.85f, floatArrayOf(-72f, -115f, -45f), 0x52),
            blob(0f, 0.7f, 0.8f, floatArrayOf(-22f, 15f, 38f), 0x4A),
            blob(0.85f, 0.95f, 0.95f, floatArrayOf(-58f, -95f, 0f), 0x57),
        )
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val grainPaint =
        Paint().apply {
            shader = BitmapShader(acrylicGrain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    private val tick = Runnable { invalidateSelf() }
    private var __baseFrom = Color.BLACK
    private var __baseTo = Color.BLACK
    private var __base = Color.BLACK
    private var __fadeStart = 0L
    private var __fading = false

    init {
        colorBlobs(AcrylicTheme.palette)
        for (blob in blobs) blob.color = blob.to
        __base = __baseTo
        if (AcrylicTheme.following) AcrylicTheme.add(this)
    }

    /** The blobs take the playing song's colors, sliding over from the old ones. */
    override fun follow(palette: AcrylicPalette) {
        for (blob in blobs) blob.from = blob.color
        __baseFrom = __base
        colorBlobs(palette)
        __fadeStart = SystemClock.uptimeMillis()
        __fading = true
        invalidateSelf()
    }

    /** What's under [x], [y] (from the top left), for picking button colors. */
    fun colorAt(x: Float, y: Float): Int {
        val width: Float = bounds.width().toFloat()
        val height: Float = bounds.height().toFloat()
        if (width <= 0f || height <= 0f) return Color.BLACK
        var color: Int = __baseTo
        for (blob in blobs) {
            color =
                blobOver(color, x, y, blob.x * width, blob.y * height, blob.radius * width, blob.to)
        }
        return color
    }

    override fun draw(canvas: Canvas) {
        val bounds: Rect = bounds
        if (bounds.isEmpty) return
        val now: Long = SystemClock.uptimeMillis()
        if (__fading) {
            val ratio: Float = ((now - __fadeStart) / FADE_MS).coerceIn(0f, 1f)
            for (blob in blobs) {
                blob.color = ColorUtils.blendARGB(blob.from, blob.to, ratio)
                blob.shader = null
            }
            __base = ColorUtils.blendARGB(__baseFrom, __baseTo, ratio)
            __fading = ratio < 1f
        }
        val width: Float = bounds.width().toFloat()
        val height: Float = bounds.height().toFloat()
        canvas.drawColor(__base)
        for (blob in blobs) {
            val radius: Float = blob.radius * width
            val shader: RadialGradient =
                blob.shader?.takeIf { blob.shaderRadius == radius }
                    ?: blobShader(radius, blob.color).also {
                        blob.shader = it
                        blob.shaderRadius = radius
                    }
            blobPaint.shader = shader
            canvas.save()
            canvas.translate(bounds.left + blob.x * width, bounds.top + blob.y * height)
            canvas.drawCircle(0f, 0f, radius, blobPaint)
            canvas.restore()
        }
        canvas.drawRect(bounds, grainPaint)
        if (!__fading) return
        unscheduleSelf(tick)
        scheduleSelf(tick, now + FRAME_MS)
    }

    /**
     * Draws what's on screen into [bitmap], whose top left sits at [left], [top] on the backdrop.
     * Touches nothing the screen draw uses, so it can run off the main thread.
     */
    fun renderInto(bitmap: Bitmap, left: Int, top: Int) {
        val width: Float = bounds.width().toFloat()
        val height: Float = bounds.height().toFloat()
        val colors: List<Int> = blobs.map { it.color }
        val canvas = Canvas(bitmap)
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.drawColor(__base)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        for ((i, blob) in blobs.withIndex()) {
            val radius: Float = blob.radius * width
            paint.shader = blobShader(radius, colors[i])
            canvas.save()
            canvas.translate(blob.x * width, blob.y * height)
            canvas.drawCircle(0f, 0f, radius, paint)
            canvas.restore()
        }
        val grain = Paint()
        grain.shader = BitmapShader(acrylicGrain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        canvas.drawRect(0f, 0f, width, height, grain)
    }

    override fun setAlpha(alpha: Int) {
        blobPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        blobPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.OPAQUE

    private fun colorBlobs(palette: AcrylicPalette?) {
        __baseTo = palette?.base ?: Color.BLACK
        val boost: Float = 1f + 0.4f * (palette?.light ?: 0f)
        for ((i, blob) in blobs.withIndex()) {
            val glow: Int = palette?.colors?.get(i)?.glow ?: Swatch.of(blob.hue, 0.75f).glow
            blob.to = ColorUtils.setAlphaComponent(glow, (blob.alpha * boost).toInt())
        }
    }

    private fun blob(x: Float, y: Float, radius: Float, offsets: FloatArray, alpha: Int): Blob {
        // A little different every time, but never a whole new layout
        val jitter = { amount: Float -> (random.nextFloat() - 0.5f) * amount }
        val hue: Float = AcrylicPalette.hue(offsets[random.nextInt(offsets.size)]) + jitter(16f)
        return Blob(
            x + jitter(0.3f),
            y + jitter(0.12f),
            radius * (1f + jitter(0.3f)),
            hue,
            alpha,
        )
    }

    private companion object {
        const val FRAME_MS = 33L
        const val FADE_MS = COLOR_FADE_MS.toFloat()
        val session: Int = Random.nextInt()
    }
}

/**
 * The art's colors over the top of a detail page, solid down to the art's bottom, then fading into
 * the blobs. See-through, the page under it shows through.
 */
class AcrylicHeader : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val target = RectF()
    private var __header: Bitmap? = null
    private var __palette: AcrylicPalette? = null
    private var __seam = 0f
    private var __shift = 0f

    /** Colors the top of the page from some art, solid down to [seam] pixels. */
    fun setHeader(palette: AcrylicPalette, seam: Float) {
        if (palette == __palette && seam == __seam) return
        val first: Boolean = __palette == null
        __palette = palette
        __seam = seam
        __header = null
        if (!first) return invalidateSelf()
        paint.alpha = 0
        ValueAnimator.ofInt(0, 255).apply {
            duration = 350
            addUpdateListener {
                paint.alpha = it.animatedValue as Int
                invalidateSelf()
            }
            start()
        }
    }

    /** How far the page has scrolled, the header colors leave with it. */
    fun setShift(shift: Float) {
        if (shift == __shift) return
        __shift = shift
        invalidateSelf()
    }

    /** [under] with the header on top, at [x], [y] from the page's top left. */
    fun colorOver(under: Int, x: Float, y: Float): Int {
        val palette: AcrylicPalette = __palette ?: return under
        val width: Float = bounds.width().toFloat()
        val headerHeight: Float = __seam + bounds.height() * TAIL
        val at: Float = y + __shift
        if (width <= 0f || at < 0f || at >= headerHeight) return under
        val seam: Float = __seam / headerHeight
        var header: Int = gradientAt(colors(palette), stops(seam), at / headerHeight)
        val room: Float = headerHeight * (1f - seam)
        for (spot in spots(palette, width, headerHeight, seam, room)) {
            header = blobOver(header, x, at, spot.x, spot.y, spot.radius, spot.color)
        }
        val alpha: Float = Color.alpha(header) / 255f * paint.alpha / 255f
        return ColorUtils.blendARGB(under, ColorUtils.setAlphaComponent(header, 0xFF), alpha)
    }

    override fun onBoundsChange(bounds: Rect) {
        __header = null
    }

    override fun draw(canvas: Canvas) {
        val bounds: Rect = bounds
        val palette: AcrylicPalette = __palette ?: return
        if (bounds.isEmpty) return
        val height: Float = __seam + bounds.height() * TAIL
        if (__shift >= height) return
        val header: Bitmap =
            __header ?: render(palette, bounds.width(), height).also { __header = it }
        target.set(
            bounds.left.toFloat(),
            bounds.top - __shift,
            bounds.right.toFloat(),
            bounds.top - __shift + height,
        )
        canvas.drawBitmap(header, null, target, paint)
    }

    // Small and stretched, the stretching blurs it for free
    private fun render(palette: AcrylicPalette, fullWidth: Int, fullHeight: Float): Bitmap {
        val width: Int = (fullWidth / SCALE).coerceAtLeast(1)
        val height: Int = (fullHeight / SCALE).toInt().coerceAtLeast(1)
        val bitmap: Bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val seam: Float = __seam / fullHeight
        val wash = Paint()
        wash.shader =
            LinearGradient(
                0f,
                0f,
                0f,
                height.toFloat(),
                colors(palette),
                stops(seam),
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), wash)
        // Kept under the seam so the art's fade meets a flat color
        val room: Float = height * (1f - seam)
        for (spot in spots(palette, width.toFloat(), height.toFloat(), seam, room)) {
            canvas.drawBlob(spot.x, spot.y, spot.radius, spot.color)
        }
        return bitmap
    }

    // Bright like the art right under it, then darker quickly so the list stays readable
    private fun colors(palette: AcrylicPalette): IntArray =
        intArrayOf(
            palette.edge,
            palette.edge,
            ColorUtils.blendARGB(palette.edge, palette.floor, 0.65f),
            ColorUtils.setAlphaComponent(palette.floor, 0),
        )

    private fun stops(seam: Float): FloatArray =
        floatArrayOf(0f, seam, seam + (1f - seam) * 0.3f, 1f)

    private class Spot(val x: Float, val y: Float, val radius: Float, val color: Int)

    private fun spots(
        palette: AcrylicPalette,
        width: Float,
        height: Float,
        seam: Float,
        room: Float,
    ): List<Spot> =
        listOf(
            Spot(
                width,
                height * seam + room * 0.35f,
                room * 0.35f,
                ColorUtils.setAlphaComponent(palette.secondary.glow, 0x70),
            ),
            Spot(
                0f,
                height * seam + room * 0.5f,
                room * 0.4f,
                ColorUtils.setAlphaComponent(palette.tertiary.glow, 0x60),
            ),
        )

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val SCALE = 8
        const val TAIL = 0.7f
    }
}

/** A [drawBlob] blob centered on 0, 0, moved into place by the canvas. */
private fun blobShader(radius: Float, color: Int): RadialGradient =
    RadialGradient(
        0f,
        0f,
        radius.coerceAtLeast(1f),
        intArrayOf(
            color,
            ColorUtils.setAlphaComponent(color, Color.alpha(color) / 2),
            ColorUtils.setAlphaComponent(color, 0),
        ),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )

val acrylicGrain: Bitmap by lazy {
    val size = 96
    val random = Random(7)
    val pixels =
        IntArray(size * size) {
            val shade: Int = if (random.nextBoolean()) 255 else 0
            Color.argb(random.nextInt(9), shade, shade, shade)
        }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

fun Canvas.drawBlob(x: Float, y: Float, radius: Float, color: Int) {
    if (radius <= 0f) return
    val paint = Paint(Paint.DITHER_FLAG)
    paint.shader =
        RadialGradient(
            x,
            y,
            radius,
            intArrayOf(
                color,
                ColorUtils.setAlphaComponent(color, Color.alpha(color) / 2),
                ColorUtils.setAlphaComponent(color, 0),
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    drawCircle(x, y, radius, paint)
}

/** [under] with a [drawBlob] blob on top, read at one point instead of drawn. */
fun blobOver(under: Int, x: Float, y: Float, cx: Float, cy: Float, radius: Float, color: Int): Int {
    if (radius <= 0f) return under
    val t: Float = hypot(x - cx, y - cy) / radius
    if (t >= 1f) return under
    // drawBlob's stops fall off in a straight line
    val alpha: Float = Color.alpha(color) / 255f * (1f - t)
    return ColorUtils.blendARGB(under, ColorUtils.setAlphaComponent(color, 0xFF), alpha)
}

/** A [LinearGradient] read at [t] (0 to 1). */
fun gradientAt(colors: IntArray, stops: FloatArray, t: Float): Int {
    if (t <= stops[0]) return colors[0]
    for (i in 1 until stops.size) {
        if (t > stops[i]) continue
        val span: Float = stops[i] - stops[i - 1]
        val ratio: Float = if (span <= 0f) 1f else (t - stops[i - 1]) / span
        return ColorUtils.blendARGB(colors[i - 1], colors[i], ratio)
    }
    return colors.last()
}
