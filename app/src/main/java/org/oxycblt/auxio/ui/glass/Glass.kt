/*
 * Copyright (c) 2026 Auxio Project
 * Glass.kt is part of Auxio.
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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.TypedValue
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.acrylic.drawBlob
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.util.getAttrColorCompat

val Context.isGlass: Boolean
    get() {
        val value = TypedValue()
        return theme.resolveAttribute(R.attr.flamingoGlass, value, true) && value.data != 0
    }

/** Themes where the page shows through rows and bars. */
val Context.isSeeThrough: Boolean
    get() = isAcrylic || isGlass

// Glass that bends what's behind it, older phones only get the static blur
val Context.isLiveGlass: Boolean
    get() = isGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

// Laid over the blur. Panes are lighter than the page, so they read as raised
object GlassTint {
    const val PAGE: Int = 0x990E0A16.toInt()
    const val PLAYER: Int = 0x800E0A16.toInt()
    const val PANE: Int = 0x66181222
    const val MILK: Int = 0x24FFFFFF
    const val RIM: Int = 0x38FFFFFF
    const val ACCENT_ALPHA: Int = 0xB3
    const val ACCENT_SOFT_ALPHA: Int = 0x66
    // Over real glass, thin enough to see through
    const val LENS: Int = 0x14FFFFFF
    const val BAR: Int = 0x73181222
    // PAGE with BAR over it, what the mini player's live glass ends up as
    const val BAR_PANE: Int = 0xC7140F1D.toInt()
}

fun Context.glassAccent(alpha: Int): Int =
    ColorUtils.setAlphaComponent(
        getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary).defaultColor,
        alpha,
    )

private const val SIZE = 48
private const val RADIUS = 5
// White text has to survive white covers
private const val BRIGHTEST = 0.45f
// How much of the light and dark patches gets flattened out, 0 to 1
private const val EVENNESS = 0.65f

/** The blurred art behind everything. Shared, so every page and pane changes together. */
object GlassWall {
    private val panes: MutableSet<Drawable> =
        Collections.newSetFromMap(WeakHashMap<Drawable, Boolean>())
    private var __plainAccent: Int = 0xFFFC1B63.toInt()
    private var __plain: Bitmap? = null
    private val plain: Bitmap
        get() = __plain ?: plainWall(__plainAccent).also { __plain = it }

    private var __art: Bitmap? = null
    private var __animator: ValueAnimator? = null

    val art: Bitmap
        get() = __art ?: plain

    var previous: Bitmap? = null
        private set

    var progress = 1f
        private set

    /** What shows with nothing playing follows the accent. */
    fun useAccent(accent: Int) {
        if (accent == __plainAccent) return
        __plainAccent = accent
        __plain = null
        if (__art == null) redraw()
    }

    fun watch(pane: Drawable) {
        panes.add(pane)
    }

    fun show(wall: Bitmap?) {
        val next: Bitmap = wall ?: plain
        if (next === art) return
        __animator?.cancel()
        previous = art
        __art = next
        progress = 0f
        __animator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 450
                addUpdateListener {
                    progress = it.animatedValue as Float
                    redraw()
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            previous = null
                            progress = 1f
                            redraw()
                        }
                    },
                )
                start()
            }
    }

    private fun redraw() {
        for (pane in panes.toList()) pane.invalidateSelf()
    }

    // For when nothing with a cover is playing
    private fun plainWall(accent: Int): Bitmap {
        val bitmap: Bitmap = createBitmap(SIZE, SIZE)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF251330.toInt())
        canvas.drawBlob(
            SIZE * 0.15f,
            SIZE * 0.1f,
            SIZE * 0.75f,
            ColorUtils.blendARGB(accent, Color.BLACK, 0.1f),
        )
        canvas.drawBlob(SIZE * 0.95f, SIZE * 0.45f, SIZE * 0.65f, 0xFF6C38C4.toInt())
        canvas.drawBlob(SIZE * 0.2f, SIZE * 0.95f, SIZE * 0.7f, 0xFF30509E.toInt())
        return bitmap
    }
}

// Tiny on purpose, stretching it up does half of the blurring
fun frost(source: Bitmap): Bitmap {
    var pixels = IntArray(SIZE * SIZE)
    source.scale(SIZE, SIZE).getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
    repeat(3) { pixels = boxBlur(boxBlur(pixels, true), false) }
    val hsl = FloatArray(3)
    val lights = FloatArray(pixels.size) { min(lightness(pixels[it]), BRIGHTEST) }
    val middle: Float = lights.average().toFloat()
    for (i in pixels.indices) {
        val light: Float = lights[i] + (middle - lights[i]) * EVENNESS
        // Shifted in RGB, off white counts as fully saturated in HSL and turns yellow when darkened
        val shift: Int = ((light - lightness(pixels[i])) * 255f).roundToInt()
        ColorUtils.colorToHSL(shifted(pixels[i], shift), hsl)
        hsl[1] = min(hsl[1] * 1.35f, 1f)
        pixels[i] = ColorUtils.HSLToColor(hsl)
    }
    return Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
}

private fun lightness(color: Int): Float {
    val red: Int = Color.red(color)
    val green: Int = Color.green(color)
    val blue: Int = Color.blue(color)
    return (maxOf(red, green, blue) + minOf(red, green, blue)) / 510f
}

private fun shifted(color: Int, by: Int): Int =
    Color.rgb(
        (Color.red(color) + by).coerceIn(0, 255),
        (Color.green(color) + by).coerceIn(0, 255),
        (Color.blue(color) + by).coerceIn(0, 255),
    )

private fun boxBlur(pixels: IntArray, across: Boolean): IntArray =
    IntArray(pixels.size) { index ->
        val x: Int = index % SIZE
        val y: Int = index / SIZE
        var red = 0
        var green = 0
        var blue = 0
        for (offset in -RADIUS..RADIUS) {
            val pixel: Int =
                if (across) pixels[y * SIZE + (x + offset).coerceIn(0, SIZE - 1)]
                else pixels[(y + offset).coerceIn(0, SIZE - 1) * SIZE + x]
            red += Color.red(pixel)
            green += Color.green(pixel)
            blue += Color.blue(pixel)
        }
        val count: Int = RADIUS * 2 + 1
        Color.rgb(red / count, green / count, blue / count)
    }
