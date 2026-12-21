/*
 * Copyright (c) 2026 Auxio Project
 * PixelArt.kt is part of Auxio.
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

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.AttributeSet
import androidx.core.graphics.ColorUtils
import androidx.core.view.updateLayoutParams
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.shape.ShapeAppearanceModel
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.util.getAttrColorCompat
import org.xmlpull.v1.XmlPullParser

private const val LIGHT = 0x66FFFFFF
private const val LIGHT_SIDE = 0x33FFFFFF
private const val SHADE = 0x59000000
private const val SHADE_SIDE = 0x2E000000
private const val GLINT = 0xCCFFFFFF.toInt()
private const val PRESSED_FILL = 0x26000000

// How many pixels wide the pixel icons and the round keys behind them are
private const val ICON_PIXELS = 12
private const val DISC_PIXELS = 24

private fun Canvas.clipOutCompat(path: Path) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) clipOutPath(path)
    else @Suppress("DEPRECATION") clipPath(path, Region.Op.DIFFERENCE)
}

fun Path.addCutRect(box: RectF, tl: Float, tr: Float, br: Float, bl: Float) {
    moveTo(box.left + tl, box.top)
    lineTo(box.right - tr, box.top)
    lineTo(box.right, box.top + tr)
    lineTo(box.right, box.bottom - br)
    lineTo(box.right - br, box.bottom)
    lineTo(box.left + bl, box.bottom)
    lineTo(box.left, box.bottom - bl)
    lineTo(box.left, box.top + tl)
    close()
}

/**
 * Light along the top and left of a key, shade along the bottom and right, cut corners included.
 */
class KeyShading(private val unit: Float) {
    private val __paint = Paint()
    private val __moved = Path()

    /** Sunk is the pushed in look: darker all over, a shadow along the top instead of the shine. */
    fun draw(
        canvas: Canvas,
        shape: Path,
        box: RectF,
        cutTop: Float,
        cutBottom: Float,
        sunk: Boolean,
        ledge: Boolean = true,
    ) {
        val u: Float = unit
        val saved: Int = canvas.save()
        canvas.clipPath(shape)
        if (sunk) {
            __paint.color = PRESSED_FILL
            canvas.drawPaint(__paint)
            if (ledge) band(canvas, shape, 0f, u, SHADE, box.left, box.top, box.right, box.bottom)
            canvas.restoreToCount(saved)
            return
        }
        val topEnd: Float = box.top + cutTop + u
        val bottomStart: Float = box.bottom - cutBottom - u * 1.5f
        band(canvas, shape, u, u, LIGHT, box.left, box.top, box.right, topEnd)
        band(canvas, shape, u, u, LIGHT_SIDE, box.left, topEnd, box.right, box.bottom)
        band(canvas, shape, -u, -u * 1.5f, SHADE, box.left, bottomStart, box.right, box.bottom)
        band(canvas, shape, -u, -u * 1.5f, SHADE_SIDE, box.left, box.top, box.right, bottomStart)
        __paint.color = GLINT
        canvas.drawRect(
            box.left + cutTop + u,
            box.top + u,
            box.left + cutTop + u * 2,
            box.top + u * 2,
            __paint,
        )
        canvas.restoreToCount(saved)
    }

    // What the shape loses when moved by dx, dy, only inside the given rows
    private fun band(
        canvas: Canvas,
        shape: Path,
        dx: Float,
        dy: Float,
        color: Int,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
    ) {
        if (b <= t) return
        val saved: Int = canvas.save()
        canvas.clipRect(l, t, r, b)
        __moved.set(shape)
        __moved.offset(dx, dy)
        canvas.clipOutCompat(__moved)
        __paint.color = color
        canvas.drawPaint(__paint)
        canvas.restoreToCount(saved)
    }
}

/** Raised key look on a button: shine on top, dark ledge below, pushed in while pressed or on. */
class PixelBevel(private val button: MaterialButton) : Drawable() {
    private val __unit: Float = button.resources.displayMetrics.density * 2f
    private val __shading = KeyShading(__unit)
    private val __box = RectF()
    private val __outline = Path()
    private val __insets = Rect()
    private var __pressed = false
    private var __on = false

    override fun draw(canvas: Canvas) {
        val fill: Int = button.backgroundTintList?.getColorForState(button.drawableState, 0) ?: 0
        val filled: Boolean = Color.alpha(fill) >= 0x40
        val sunk: Boolean = __pressed || __on
        if (!filled && !sunk) return
        val u: Float = __unit
        val s: Float = button.strokeWidth.toFloat()
        // Icon buttons are inset at the sides too, MaterialButton only tells the other two
        button.background?.getPadding(__insets)
        __box.set(
            bounds.left + __insets.left + s,
            bounds.top + button.insetTop + s,
            bounds.right - __insets.right - s,
            bounds.bottom - button.insetBottom - s,
        )
        if (__box.width() < u * 4 || __box.height() < u * 4) return
        val model: ShapeAppearanceModel = button.shapeAppearanceModel
        val tl: Float = max(model.topLeftCornerSize.getCornerSize(__box) - s, 0f)
        val tr: Float = max(model.topRightCornerSize.getCornerSize(__box) - s, 0f)
        val br: Float = max(model.bottomRightCornerSize.getCornerSize(__box) - s, 0f)
        val bl: Float = max(model.bottomLeftCornerSize.getCornerSize(__box) - s, 0f)
        __outline.rewind()
        __outline.addCutRect(__box, tl, tr, br, bl)
        __shading.draw(canvas, __outline, __box, max(tl, tr), max(br, bl), sunk, filled)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val pressed: Boolean = android.R.attr.state_pressed in state
        val on: Boolean = android.R.attr.state_checked in state
        if (pressed == __pressed && on == __on) return false
        __pressed = pressed
        __on = on
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Outline, shine and ledge over a round-cornered or cut FAB, which has no stroke of its own. */
class FabBevel(private val fab: FloatingActionButton) : Drawable() {
    private val __dp: Float = fab.resources.displayMetrics.density
    private val __shading = KeyShading((__dp * 2f).roundToInt().toFloat())
    private val __paint = Paint().apply { color = fab.context.getColor(R.color.retro_outline) }
    private val __outer = Path()
    private val __inner = Path()
    private val __ring = Path()
    private val __box = RectF()
    private var __cut = 0f
    private var __stroke = 0f
    private var __sunk = false

    override fun onBoundsChange(bounds: Rect) {
        __stroke = 2 * __dp
        __cut =
            fab.shapeAppearanceModel.topLeftCornerSize
                .getCornerSize(RectF(bounds))
                .coerceAtMost(
                    bounds.width() / 2f,
                )
        __box.set(bounds)
        __outer.rewind()
        __outer.addCutRect(__box, __cut, __cut, __cut, __cut)
        __box.inset(__stroke, __stroke)
        val inner: Float = max(__cut - __stroke / 2, 0f)
        __inner.rewind()
        __inner.addCutRect(__box, inner, inner, inner, inner)
        __ring.set(__outer)
        __ring.op(__inner, Path.Op.DIFFERENCE)
    }

    override fun draw(canvas: Canvas) {
        if (__box.width() < __dp * 8 || __box.height() < __dp * 8) return
        canvas.drawPath(__ring, __paint)
        val cut: Float = max(__cut - __stroke, 0f)
        __shading.draw(canvas, __inner, __box, cut, cut, __sunk)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val sunk: Boolean = android.R.attr.state_pressed in state
        if (sunk == __sunk) return false
        __sunk = sunk
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A raised key like the buttons, without the drop shadow and ripple. */
fun FloatingActionButton.pixelFab() {
    if (foreground is FabBevel) return
    compatElevation = 0f
    compatPressedTranslationZ = 0f
    compatHoveredFocusedTranslationZ = 0f
    setRippleColor(Color.TRANSPARENT)
    foreground = FabBevel(this)
}

fun MaterialButton.pixelBevel() {
    foreground = PixelBevel(this)
    // Ripples fade, the press stands in for them
    rippleColor = ColorStateList.valueOf(Color.TRANSPARENT)
    pixelToggle()
}

internal val Context.accentColor: Int
    get() = getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary).defaultColor

/** Switched on stays pushed in with a pink icon and text, no checkmark. */
fun MaterialButton.pixelToggle() {
    if (!isCheckable) return
    val pink: Int = context.accentColor
    iconTint = iconTint.pinkWhenOn(pink)
    setTextColor(textColors.pinkWhenOn(pink))
}

fun ColorStateList?.pinkWhenOn(pink: Int): ColorStateList {
    val off = intArrayOf(-android.R.attr.state_enabled)
    val idle: Int = this?.defaultColor ?: Color.WHITE
    return ColorStateList(
        arrayOf(off, intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(this?.getColorForState(off, idle) ?: idle, pink, idle),
    )
}

/** Raised pixel key behind views that aren't Material buttons, stays pushed in while on. */
class PixelKey(context: Context) : Drawable() {
    private val __unit: Float =
        (context.resources.displayMetrics.density * 2f).roundToInt().toFloat()
    private val __shading = KeyShading(__unit)
    private val __paint = Paint()
    private val __outer = Path()
    private val __inner = Path()
    private val __box = RectF()
    private val __outline: Int = context.getColor(R.color.retro_outline)
    private val __fill: Int = context.getColor(R.color.retro_button)
    private var __pressed = false
    private var __on = false

    override fun onBoundsChange(bounds: Rect) {
        val u: Float = __unit
        val cut: Float = u * 2
        __box.set(bounds)
        __outer.rewind()
        __outer.addCutRect(__box, cut, cut, cut, cut)
        __box.inset(u, u)
        __inner.rewind()
        __inner.addCutRect(__box, cut - u / 2, cut - u / 2, cut - u / 2, cut - u / 2)
    }

    override fun draw(canvas: Canvas) {
        if (__box.width() < __unit * 4 || __box.height() < __unit * 4) return
        __paint.color = __outline
        canvas.drawPath(__outer, __paint)
        __paint.color = __fill
        canvas.drawPath(__inner, __paint)
        val cut: Float = __unit * 1.5f
        __shading.draw(canvas, __inner, __box, cut, cut, __pressed || __on)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val pressed: Boolean = android.R.attr.state_pressed in state
        val on: Boolean =
            android.R.attr.state_checked in state || android.R.attr.state_activated in state
        if (pressed == __pressed && on == __on) return false
        __pressed = pressed
        __on = on
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Round raised key made of [unit] sized pixels, lit top left with a ledge at the bottom right. */
class PixelDisc(context: Context, private val fill: Int, private val unit: Int) : Drawable() {
    private val __paint = Paint()
    private val __outer = Path()
    private val __inner = Path()
    private val __lit = Path()
    private val __ledge = Path()
    private val __dip = Path()
    private val __box = RectF()
    private val __outline: Int = context.getColor(R.color.retro_outline)
    private var __pressed = false

    override fun onBoundsChange(bounds: Rect) {
        val u: Float = unit.toFloat()
        val size: Int = unit * DISC_PIXELS
        // Whole pixels, or it wouldn't line up with the icon
        val left: Float = bounds.left + ((bounds.width() - size) / 2).toFloat()
        val top: Float = bounds.top + ((bounds.height() - size) / 2).toFloat()
        __box.set(left, top, left + size, top + size)
        __outer.rewind()
        __outer.addSteppedRect(__box, u, DISC_PIXELS / 2)
        __inner.rewind()
        __inner.addSteppedRect(
            RectF(__box).apply { inset(u, u) },
            u,
            DISC_PIXELS / 2 - 1,
        )
        __ledge.op(__inner, moved(-u, -u * 2), Path.Op.DIFFERENCE)
        __lit.op(__inner, moved(u, u), Path.Op.DIFFERENCE)
        __lit.op(__ledge, Path.Op.DIFFERENCE)
        __dip.op(__inner, moved(0f, u), Path.Op.DIFFERENCE)
    }

    private fun moved(dx: Float, dy: Float) = Path(__inner).apply { offset(dx, dy) }

    override fun draw(canvas: Canvas) {
        stamp(canvas, __outer, __outline)
        stamp(canvas, __inner, fill)
        if (__pressed) {
            stamp(canvas, __inner, PRESSED_FILL)
            stamp(canvas, __dip, SHADE)
            return
        }
        val u: Float = unit.toFloat()
        val litEnd: Float = __box.top + u * 10
        val ledgeStart: Float = __box.top + u * 14
        stamp(canvas, __lit, LIGHT, bottom = litEnd)
        stamp(canvas, __lit, LIGHT_SIDE, top = litEnd)
        stamp(canvas, __ledge, SHADE_SIDE, bottom = ledgeStart)
        stamp(canvas, __ledge, SHADE, top = ledgeStart)
        __paint.color = GLINT
        val x: Float = __box.left + u * 6
        val y: Float = __box.top + u * 4
        canvas.drawRect(x + u, y, x + u * 3, y + u, __paint)
        canvas.drawRect(x, y + u, x + u, y + u * 2, __paint)
    }

    private fun stamp(
        canvas: Canvas,
        path: Path,
        color: Int,
        top: Float = __box.top,
        bottom: Float = __box.bottom,
    ) {
        val saved: Int = canvas.save()
        canvas.clipRect(__box.left, top, __box.right, bottom)
        __paint.color = color
        canvas.drawPath(path, __paint)
        canvas.restoreToCount(saved)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val pressed: Boolean = android.R.attr.state_pressed in state
        if (pressed == __pressed) return false
        __pressed = pressed
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Round pixel key, resized a touch so its pixels are the same size as the icon's. */
fun MaterialButton.pixelDisc(fill: Int) {
    val unit: Int = max((iconSize / ICON_PIXELS.toFloat()).roundToInt(), 1)
    iconSize = unit * ICON_PIXELS
    updateLayoutParams {
        width = unit * DISC_PIXELS
        height = unit * DISC_PIXELS
    }
    foreground = null
    background = PixelDisc(context, fill, unit)
}

/**
 * One key in the nav bar's strip, like a tape deck's piano keys. Down while pressed or open: the
 * face drops by [push] and the lip under it shrinks.
 */
class StripKey(context: Context) : Drawable() {
    private val __unit: Float =
        (context.resources.displayMetrics.density * 2f).roundToInt().toFloat()
    private val __paint = Paint()
    private val __outline: Int = context.getColor(R.color.retro_outline)
    private val __fill: Int = context.getColor(R.color.retro_button)
    private val __lip: Int = ColorUtils.blendARGB(__fill, Color.BLACK, 0.35f)
    private var __down = false

    val push: Float
        get() = __unit * 2

    /** Only the last key closes the strip on its right, the rest share the next key's seam. */
    var last = false
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        val u: Float = __unit
        val l: Float = bounds.left.toFloat()
        val t: Float = bounds.top.toFloat()
        val r: Float = bounds.right.toFloat()
        val b: Float = bounds.bottom.toFloat()
        if (r - l < u * 6 || b - t < u * 10) return
        __paint.color = __outline
        canvas.drawRect(l, t, r, b, __paint)
        val drop: Float = if (__down) push else 0f
        val fl: Float = l + u
        val fr: Float = if (last) r - u else r
        val ft: Float = t + u + drop
        val fb: Float = b - u * 4 + drop
        __paint.color = __lip
        canvas.drawRect(fl, fb, fr, b - u, __paint)
        __paint.color = __fill
        canvas.drawRect(fl, ft, fr, fb, __paint)
        if (__down) {
            __paint.color = PRESSED_FILL
            canvas.drawRect(fl, ft, fr, fb, __paint)
            __paint.color = SHADE
            canvas.drawRect(fl, ft, fr, ft + u, __paint)
            return
        }
        __paint.color = LIGHT
        canvas.drawRect(fl, ft, fr, ft + u, __paint)
        __paint.color = LIGHT_SIDE
        canvas.drawRect(fl, ft + u, fl + u, fb, __paint)
        __paint.color = SHADE_SIDE
        canvas.drawRect(fr - u, ft + u, fr, fb, __paint)
        __paint.color = SHADE
        canvas.drawRect(fl, fb - u, fr, fb, __paint)
        __paint.color = GLINT
        canvas.drawRect(fl + u, ft, fl + u * 2, ft + u, __paint)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val down: Boolean =
            android.R.attr.state_pressed in state || android.R.attr.state_checked in state
        if (down == __down) return false
        __down = down
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
}

/**
 * Raised panel behind dialogs and sheets: dark outline, lit top and left, shaded bottom and right.
 */
class PixelPanel() : Drawable() {
    private var __unit = 0f
    private val __paint = Paint()
    private var __outline = 0
    private var __fill = 0
    private val __outer = Path()
    private val __inner = Path()
    private val __light = Path()
    private val __shade = Path()

    constructor(context: Context) : this() {
        setUp(context.resources, context.theme)
    }

    // Popup menus inflate it from px_popup_bg
    override fun inflate(
        r: Resources,
        parser: XmlPullParser,
        attrs: AttributeSet,
        theme: Resources.Theme?,
    ) {
        super.inflate(r, parser, attrs, theme)
        setUp(r, theme)
    }

    private fun setUp(r: Resources, theme: Resources.Theme?) {
        __unit = (r.displayMetrics.density * 2f).roundToInt().toFloat()
        __outline = r.getColor(R.color.retro_outline, theme)
        __fill = r.getColor(R.color.retro_panel, theme)
    }

    override fun onBoundsChange(bounds: Rect) {
        val u: Float = __unit
        __outer.reset()
        __outer.addSteppedRect(RectF(bounds), u, PANEL_RADIUS)
        __inner.reset()
        __inner.addSteppedRect(RectF(bounds).apply { inset(u, u) }, u, PANEL_RADIUS - 1)
        val moved = Path(__inner)
        moved.offset(u, u)
        __light.op(__inner, moved, Path.Op.DIFFERENCE)
        moved.set(__inner)
        moved.offset(-u, -u * 2)
        __shade.op(__inner, moved, Path.Op.DIFFERENCE)
    }

    override fun getPadding(padding: Rect): Boolean {
        val edge: Int = (__unit * 2).toInt()
        padding.set(edge, edge, edge, edge)
        return true
    }

    override fun draw(canvas: Canvas) {
        __paint.color = __outline
        canvas.drawPath(__outer, __paint)
        __paint.color = __fill
        canvas.drawPath(__inner, __paint)
        __paint.color = 0x40FFFFFF
        canvas.drawPath(__light, __paint)
        __paint.color = 0x66000000
        canvas.drawPath(__shade, __paint)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private const val PANEL_RADIUS = 4

/**
 * A text field sunk into the page: dark outline, a thin light border, a darker flat fill, no bevel.
 * The border turns pink while typing.
 */
class PixelField(context: Context) : Drawable() {
    private val __unit: Float =
        (context.resources.displayMetrics.density * 2f).roundToInt().toFloat()
    private val __paint = Paint()
    private val __outline: Int = context.getColor(R.color.retro_outline)
    private val __border: Int = context.getColor(R.color.retro_highlight)
    private val __accent: Int = context.accentColor
    private val __fill: Int =
        ColorUtils.blendARGB(context.getColor(R.color.retro_page), Color.BLACK, 0.45f)
    private val __outer = Path()
    private val __ring = Path()
    private val __inner = Path()
    private var __focused = false

    override fun onBoundsChange(bounds: Rect) {
        val u: Float = __unit
        __outer.reset()
        __outer.addSteppedRect(RectF(bounds), u, 3)
        __ring.reset()
        __ring.addSteppedRect(RectF(bounds).apply { inset(u, u) }, u, 2)
        __inner.reset()
        __inner.addSteppedRect(RectF(bounds).apply { inset(u * 2, u * 2) }, u, 1)
    }

    override fun draw(canvas: Canvas) {
        __paint.color = __outline
        canvas.drawPath(__outer, __paint)
        __paint.color = if (__focused) __accent else __border
        canvas.drawPath(__ring, __paint)
        __paint.color = __fill
        canvas.drawPath(__inner, __paint)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val focused: Boolean = android.R.attr.state_focused in state
        if (focused == __focused) return false
        __focused = focused
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Pixel circle, whole rows of [unit] so the edge steps. */
fun Canvas.drawPixelDisc(cx: Float, cy: Float, radius: Float, unit: Float, paint: Paint) {
    val rows: Int = (radius / unit).roundToInt()
    for (i in -rows until rows) {
        val dy: Float = (i + 0.5f) * unit
        val half: Float = sqrt(max(radius * radius - dy * dy, 0f))
        val w: Float = (half / unit).roundToInt() * unit
        if (w <= 0f) continue
        drawRect(cx - w, cy + i * unit, cx + w, cy + (i + 1) * unit, paint)
    }
}

/** Raised pixel ball: outline, lit top left, shaded bottom right. */
fun Canvas.drawPixelBall(
    cx: Float,
    cy: Float,
    radius: Float,
    unit: Float,
    fill: Int,
    outline: Int,
    paint: Paint,
) {
    paint.color = outline
    drawPixelDisc(cx, cy, radius + unit, unit, paint)
    paint.color = ColorUtils.blendARGB(fill, Color.BLACK, 0.35f)
    drawPixelDisc(cx, cy, radius, unit, paint)
    paint.color = ColorUtils.blendARGB(fill, Color.WHITE, 0.45f)
    drawPixelDisc(cx - unit, cy - unit, radius - unit, unit, paint)
    paint.color = fill
    drawPixelDisc(cx, cy, radius - unit, unit, paint)
}

/**
 * Dark outline and a drop shadow around a pixel icon, half an icon pixel thick so the white inside
 * stays the thick part. Tint still lands on the icon itself.
 */
class OutlinedIcon(private val icon: Drawable, private val outline: Int) :
    Drawable(), Drawable.Callback {
    private val __filter = PorterDuffColorFilter(outline, PorterDuff.Mode.SRC_IN)
    private var __drawing = false
    private var __filterOutside: ColorFilter? = null

    init {
        icon.callback = this
    }

    override fun draw(canvas: Canvas) {
        // 12 px grid, so this is half a pixel
        val o: Float = bounds.width() / 24f
        __drawing = true
        icon.colorFilter = __filter
        for ((dx, dy) in SHADOW) {
            canvas.translate(dx * o, dy * o)
            icon.draw(canvas)
            canvas.translate(-dx * o, -dy * o)
        }
        icon.colorFilter = __filterOutside
        icon.draw(canvas)
        __drawing = false
    }

    override fun onBoundsChange(bounds: Rect) {
        icon.bounds = bounds
    }

    override fun getIntrinsicWidth() = icon.intrinsicWidth

    override fun getIntrinsicHeight() = icon.intrinsicHeight

    override fun isStateful() = icon.isStateful

    override fun onStateChange(state: IntArray): Boolean = icon.setState(state)

    override fun setTintList(tint: ColorStateList?) = icon.setTintList(tint)

    override fun setTintMode(tintMode: PorterDuff.Mode?) = icon.setTintMode(tintMode)

    override fun setAlpha(alpha: Int) {
        icon.alpha = alpha
    }

    override fun getAlpha() = icon.alpha

    override fun setColorFilter(colorFilter: ColorFilter?) {
        __filterOutside = colorFilter
        icon.colorFilter = colorFilter
    }

    override fun mutate(): Drawable {
        icon.mutate()
        return this
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        icon.setVisible(visible, restart)
        return super.setVisible(visible, restart)
    }

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun invalidateDrawable(who: Drawable) {
        if (!__drawing) invalidateSelf()
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) =
        scheduleSelf(what, `when`)

    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)

    override fun getConstantState(): ConstantState? {
        val inner: ConstantState = icon.constantState ?: return null
        return object : ConstantState() {
            override fun newDrawable() = OutlinedIcon(inner.newDrawable(), outline)

            override fun newDrawable(res: Resources?) =
                OutlinedIcon(inner.newDrawable(res), outline)

            override fun newDrawable(res: Resources?, theme: Resources.Theme?) =
                OutlinedIcon(inner.newDrawable(res, theme), outline)

            override fun getChangingConfigurations() = inner.changingConfigurations
        }
    }

    private companion object {
        // Drop shadow first, then the outline all around
        val SHADOW =
            listOf(
                0f to 2f,
                1f to 2f,
                -1f to -1f,
                0f to -1f,
                1f to -1f,
                -1f to 0f,
                1f to 0f,
                -1f to 1f,
                0f to 1f,
                1f to 1f,
            )
    }
}

/**
 * Pixel rounded rectangle, every edge on whole pixels so clipping to it stays crisp. Corner rows go
 * in by [radius] steps of [unit].
 */
fun Path.addSteppedRect(rect: RectF, unit: Float, radius: Int) {
    val insets =
        IntArray(radius) { i ->
            val dy: Float = radius - (i + 0.5f)
            (radius - sqrt(radius * radius - dy * dy)).roundToInt()
        }
    // Clockwise outline, top left corner rows going down
    moveTo(rect.left + insets.first() * unit, rect.top)
    lineTo(rect.right - insets.first() * unit, rect.top)
    for (i in insets.indices) {
        lineTo(rect.right - insets[i] * unit, rect.top + i * unit)
        lineTo(rect.right - insets[i] * unit, rect.top + (i + 1) * unit)
    }
    for (i in insets.indices.reversed()) {
        lineTo(rect.right - insets[i] * unit, rect.bottom - (i + 1) * unit)
        lineTo(rect.right - insets[i] * unit, rect.bottom - i * unit)
    }
    for (i in insets.indices) {
        lineTo(rect.left + insets[i] * unit, rect.bottom - i * unit)
        lineTo(rect.left + insets[i] * unit, rect.bottom - (i + 1) * unit)
    }
    for (i in insets.indices.reversed()) {
        lineTo(rect.left + insets[i] * unit, rect.top + (i + 1) * unit)
        lineTo(rect.left + insets[i] * unit, rect.top + i * unit)
    }
    close()
}

/**
 * Frame for the player cover: dark outline, a pink band with a lit top and a shaded bottom, then a
 * thin dark line against the art. [outer] is what the cover clips to.
 */
class PixelFrame(context: Context, unitDp: Float = PLAYER_UNIT_DP) : Drawable() {
    /** Size of one of its pixels. */
    var unit: Float = (context.resources.displayMetrics.density * unitDp).roundToInt().toFloat()
        private set

    private val __paint = Paint()
    private val __outline: Int = context.getColor(R.color.retro_outline)
    private val __pink: Int = context.accentColor
    private val __pinkLight: Int =
        context.getAttrColorCompat(R.attr.flamingoAccentLight).defaultColor
    private val __pinkDark: Int = context.getAttrColorCompat(R.attr.flamingoAccentDark).defaultColor
    val outer = Path()
    private val __edge = Path()
    private val __band = Path()
    private val __rim = Path()
    private val __shadow = Path()
    private val __body = RectF()

    /** For moving and growing at the same time. */
    fun place(bounds: Rect, unit: Float) {
        this.unit = unit
        if (bounds == this.bounds) onBoundsChange(bounds) else this.bounds = bounds
    }

    override fun onBoundsChange(bounds: Rect) {
        // The frame leaves this much room at its right and bottom
        val shadowOffset: Float = unit * 2f
        __body.set(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right - shadowOffset,
            bounds.bottom - shadowOffset,
        )
        val rings: List<Path> =
            List(4) { i ->
                val inset: Float = unit * (i + 1)
                Path().apply {
                    addSteppedRect(
                        RectF(__body).apply { inset(inset, inset) },
                        unit,
                        max(RADIUS - i - 1, 1),
                    )
                }
            }
        outer.reset()
        outer.addSteppedRect(RectF(__body), unit, RADIUS)
        __edge.op(outer, rings[0], Path.Op.DIFFERENCE)
        __band.op(rings[0], rings[2], Path.Op.DIFFERENCE)
        __rim.op(rings[2], rings[3], Path.Op.DIFFERENCE)
        // Falls to the right and bottom, only what sticks out past the frame
        val shifted = Path(outer)
        shifted.offset(shadowOffset, shadowOffset)
        __shadow.op(shifted, outer, Path.Op.DIFFERENCE)
    }

    override fun draw(canvas: Canvas) {
        val u: Float = unit
        val l: Float = __body.left
        val t: Float = __body.top
        val r: Float = __body.right
        val b: Float = __body.bottom
        fill(canvas, __shadow, SHADOW_COLOR)
        fill(canvas, __edge, __outline)
        fill(canvas, __band, __pink)
        // Shine along the top of the pink, shade along the bottom
        canvas.save()
        canvas.clipPath(__band)
        __paint.color = __pinkLight
        canvas.drawRect(l, t, r, t + u * 2, __paint)
        __paint.color = __pinkDark
        canvas.drawRect(l, b - u * 2, r, b, __paint)
        canvas.restore()
        fill(canvas, __rim, __outline)
        // Glint in the top left
        __paint.color = Color.WHITE
        canvas.drawRect(l + u * 4, t + u, l + u * 6, t + u * 2, __paint)
    }

    private fun fill(canvas: Canvas, path: Path, color: Int) {
        __paint.color = color
        canvas.drawPath(path, __paint)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val PLAYER_UNIT_DP = 3f
        const val MINI_UNIT_DP = 1f
        private const val RADIUS = 5
        private val SHADOW_COLOR: Int = Color.argb(140, 0, 0, 0)
    }
}
