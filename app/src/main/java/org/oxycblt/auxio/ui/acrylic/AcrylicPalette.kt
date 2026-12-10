/*
 * Copyright (c) 2026 Auxio Project
 * AcrylicPalette.kt is part of Auxio.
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

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.util.TypedValue
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.sqrt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.accent.Accent

val Context.isAcrylic: Boolean
    get() {
        val value = TypedValue()
        return theme.resolveAttribute(R.attr.flamingoAcrylic, value, true) && value.data != 0
    }

/**
 * One color in all the shades the UI needs.
 *
 * @param glow The blurred blobs in backgrounds
 * @param fill Dark button and pill backgrounds
 * @param content Bright icons and text on top of [fill]
 */
data class Swatch(val glow: Int, val fill: Int, val content: Int) {
    fun blend(other: Swatch, ratio: Float) =
        Swatch(
            ColorUtils.blendARGB(glow, other.glow, ratio),
            ColorUtils.blendARGB(fill, other.fill, ratio),
            ColorUtils.blendARGB(content, other.content, ratio),
        )

    val fillList: ColorStateList
        get() = ColorStateList.valueOf(fill)

    // Toggles that are off get dimmed, so they still read apart from the on ones
    val iconList: ColorStateList
        get() =
            ColorStateList(
                arrayOf(
                    intArrayOf(-android.R.attr.state_enabled),
                    intArrayOf(android.R.attr.state_checkable, -android.R.attr.state_checked),
                    intArrayOf(),
                ),
                intArrayOf(
                    ColorUtils.setAlphaComponent(content, 0x61),
                    ColorUtils.setAlphaComponent(content, 0x80),
                    content,
                ),
            )

    // Same states as sel_row_text_primary, with this color in place of the accent
    val rowTextList: ColorStateList
        get() =
            ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_selected),
                    intArrayOf(android.R.attr.state_activated),
                    intArrayOf(-android.R.attr.state_enabled),
                    intArrayOf(),
                ),
                intArrayOf(
                    content,
                    ColorUtils.setAlphaComponent(content, 0x99),
                    0x80FFFFFF.toInt(),
                    Color.WHITE,
                ),
            )

    companion object {
        fun of(hue: Float, saturation: Float): Swatch {
            val wrapped: Float = (hue + 360f) % 360f
            val color = { s: Float, l: Float -> ColorUtils.HSLToColor(floatArrayOf(wrapped, s, l)) }
            return Swatch(
                color(saturation.coerceIn(0.4f, 0.85f), 0.4f),
                ColorUtils.setAlphaComponent(color(saturation * 0.6f, 0.08f), 0xE6),
                color(saturation.coerceIn(0.55f, 0.95f), 0.8f),
            )
        }

        /** Like [of], but a bright cover ([light] 0 to 1) gets brighter shades. */
        fun lit(hue: Float, saturation: Float, light: Float): Swatch {
            val wrapped: Float = (hue + 360f) % 360f
            val grey: Boolean = saturation < GREY
            val glow: Float = if (grey) saturation else saturation.coerceIn(0.4f, 0.85f)
            val content: Float = if (grey) saturation else saturation.coerceIn(0.55f, 0.95f)
            return Swatch(
                // White text sits on the glow, much brighter and it stops being readable
                shade(wrapped, glow, between(0.36f, 0.5f, light)),
                ColorUtils.setAlphaComponent(
                    shade(wrapped, saturation * 0.75f, between(0.08f, 0.19f, light)),
                    0xE6,
                ),
                ColorUtils.HSLToColor(floatArrayOf(wrapped, content, if (grey) 0.88f else 0.8f)),
            )
        }
    }
}

private const val GREY = 0.15f

private fun between(from: Float, to: Float, ratio: Float): Float = from + (to - from) * ratio

/** How bright [color] looks, 0 to 1. HSL calls yellow and blue equally light, eyes don't. */
private fun brightness(color: Int): Float =
    (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f

/** The shade of a hue that looks as bright as [target]. */
private fun shade(hue: Float, saturation: Float, target: Float): Int {
    var low = 0f
    var high = 1f
    repeat(10) {
        val middle: Float = (low + high) / 2f
        val color: Int = ColorUtils.HSLToColor(floatArrayOf(hue, saturation, middle))
        if (brightness(color) < target) low = middle else high = middle
    }
    return ColorUtils.HSLToColor(floatArrayOf(hue, saturation, (low + high) / 2f))
}

/**
 * Colors taken from a cover.
 *
 * @param edge What the bottom of the cover fades into, close to the cover even when it's bright
 * @param floor The bottom of pages, also the mini player, queue and nav bar
 * @param base What's behind the blobs, black unless the cover is bright
 * @param light How bright the cover is, 0 to 1
 * @param colors The cover's colors, most used first. Always [SET_SIZE] long
 * @param grid The cover shrunk to [GRID] x [GRID], for what sits behind buttons on top of it
 */
data class AcrylicPalette(
    val edge: Int,
    val floor: Int,
    val base: Int,
    val light: Float,
    val colors: List<Swatch>,
    val grid: IntArray,
) {
    val primary: Swatch
        get() = colors[0]

    val secondary: Swatch
        get() = colors[1]

    val tertiary: Swatch
        get() = colors[2]

    fun blend(other: AcrylicPalette, ratio: Float) =
        AcrylicPalette(
            ColorUtils.blendARGB(edge, other.edge, ratio),
            ColorUtils.blendARGB(floor, other.floor, ratio),
            ColorUtils.blendARGB(base, other.base, ratio),
            between(light, other.light, ratio),
            colors.indices.map { colors[it].blend(other.colors[it], ratio) },
            IntArray(grid.size) { ColorUtils.blendARGB(grid[it], other.grid[it], ratio) },
        )

    /** The cover's color at [u], [v] (0 to 1 across and down). */
    fun coverAt(u: Float, v: Float): Int {
        val x: Int = (u * GRID).toInt().coerceIn(0, GRID - 1)
        val y: Int = (v * GRID).toInt().coerceIn(0, GRID - 1)
        return grid[y * GRID + x]
    }

    /**
     * The color from [colors] that stands out the most against [behind], so the one sitting across
     * the color wheel from it. A close runner up gets blended in, so neighbours shade into each
     * other instead of jumping.
     */
    fun against(behind: Int): Swatch {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(behind, hsl)
        // Greys and near blacks have no hue to stand against, the most used colors win there
        val chroma: Float = (hsl[1] * (1f - abs(2f * hsl[2] - 1f)) * 4f).coerceIn(0f, 1f)
        val opposite: Float = hsl[0] + 180f
        val hues = FloatArray(colors.size)
        val scores = FloatArray(colors.size)
        for (i in colors.indices) {
            ColorUtils.colorToHSL(colors[i].glow, hsl)
            hues[i] = hsl[0]
            val closeness: Float =
                if (hsl[1] < GREY) 0.5f else 1f - hueDistance(hsl[0], opposite) / 180f
            scores[i] = chroma * closeness + (1f - chroma) * RANK[i]
        }
        val best: Int = scores.indices.maxBy { scores[it] }
        val next: Int =
            scores.indices.filter { it != best }.maxByOrNull { scores[it] } ?: return colors[best]
        // Mixing far apart hues would go muddy
        if (hueDistance(hues[best], hues[next]) > 90f) return colors[best]
        val ratio: Float = 0.5f * (1f - (scores[best] - scores[next]) / 0.25f).coerceIn(0f, 1f)
        return colors[best].blend(colors[next], ratio)
    }

    companion object {
        private const val PINK = 340f
        const val GRID = 8
        const val SET_SIZE = 5
        private val RANK = floatArrayOf(1f, 0.8f, 0.65f, 0.5f, 0.4f)

        private var __hue = PINK
        private var __spread = 1f

        /** The accent's hue, turned [offset] degrees for the shades next to it. */
        fun hue(offset: Float = 0f): Float = __hue + offset * __spread

        // Used when there's no cover, or it has no real color in it
        var DEFAULT: AcrylicPalette = fallback()
            private set

        // Set by the activity before anything gets colored
        fun follow(context: Context, accent: Accent) {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(context.getColor(accent.primary), hsl)
            val pink: Boolean = accent.index == Accent.DEFAULT
            val hue: Float = if (pink) PINK else hsl[0]
            // Pink wanders off into violet, the others stay close or blue ends up green
            val spread: Float = if (pink) 1f else 0.4f
            if (hue == __hue && spread == __spread) return
            __hue = hue
            __spread = spread
            DEFAULT = fallback()
        }

        private fun fallback(): AcrylicPalette {
            val edge: Int = ColorUtils.HSLToColor(floatArrayOf(hue(), 0.4f, 0.2f))
            val base: Int = ColorUtils.HSLToColor(floatArrayOf(hue(), 0.25f, 0.05f))
            return AcrylicPalette(
                edge,
                ColorUtils.blendARGB(edge, base, 0.7f),
                Color.BLACK,
                0f,
                listOf(
                    Swatch.of(hue(), 0.85f),
                    Swatch.of(hue(-35f), 0.65f),
                    Swatch.of(hue(-75f), 0.6f),
                    Swatch.of(hue(30f), 0.7f),
                    Swatch.of(hue(-105f), 0.6f),
                ),
                IntArray(GRID * GRID) { edge },
            )
        }

        private const val BINS = 24

        fun from(bitmap: Bitmap): AcrylicPalette {
            val width: Int = bitmap.width
            val height: Int = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

            val weights = FloatArray(BINS)
            val hues = FloatArray(BINS)
            val saturations = FloatArray(BINS)
            val lights = FloatArray(BINS)
            val hsl = FloatArray(3)
            var total = 0f
            var colored = 0
            var pale = 0
            var red = 0L
            var green = 0L
            var blue = 0L
            val edgeStart: Int = width * (height * 17 / 20)
            for (i in pixels.indices) {
                val pixel: Int = pixels[i]
                if (i >= edgeStart) {
                    red += (pixel shr 16) and 0xFF
                    green += (pixel shr 8) and 0xFF
                    blue += pixel and 0xFF
                }
                ColorUtils.colorToHSL(pixel, hsl)
                val bright: Float = brightness(pixel)
                total += bright
                // Near black and near white have no usable hue
                val chroma: Float = hsl[1] * (1f - abs(hsl[2] - 0.5f) * 2f)
                if (chroma < 0.08f) {
                    if (bright > 0.6f) pale++
                    continue
                }
                colored++
                // Or a few dark or strong spots beat a whole pastel cover
                val weight: Float = sqrt(chroma) * (0.25f + bright)
                val bin: Int = (hsl[0] / 360f * BINS).toInt().coerceIn(0, BINS - 1)
                weights[bin] += weight
                hues[bin] += hsl[0] * weight
                saturations[bin] += hsl[1] * weight
                lights[bin] += bright * weight
            }
            val light: Float = ((total / pixels.size - 0.12f) / 0.63f).coerceIn(0f, 1f)
            val share: Float = colored.toFloat() / pixels.size
            val grey: Boolean = share < 0.025f
            // Dark with no color in it, the accent does more there than grey would
            if (grey && light < 0.3f) return DEFAULT

            val count: Long = (pixels.size - edgeStart).coerceAtLeast(1).toLong()
            val edge: Int =
                Color.rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
            val picked = mutableListOf<Int>()
            for (bin in weights.indices.sortedByDescending { weights[it] }) {
                if (picked.size == SET_SIZE || weights[bin] <= 0f) break
                // Neighbouring bins would just be the same color again
                if (picked.all { binDistance(it, bin) > 2 }) picked.add(bin)
            }
            ColorUtils.colorToHSL(edge, hsl)
            val hue: Float = if (grey) hsl[0] else hues[picked[0]] / weights[picked[0]]
            val saturation: Float = if (grey) 0.06f else saturations[picked[0]] / weights[picked[0]]
            val swatches = mutableListOf<Swatch>()
            if (grey) swatches.add(Swatch.lit(hue, saturation, light))
            else
                picked.mapTo(swatches) {
                    Swatch.lit(
                        hues[it] / weights[it],
                        saturations[it] / weights[it],
                        (light + lights[it] / weights[it]) / 2f,
                    )
                }
            // Mostly white covers bring their white along
            if (!grey && pale > pixels.size * 0.35f) swatches.add(1, Swatch.lit(hue, 0.1f, light))
            if (swatches.size > SET_SIZE) swatches.removeAt(SET_SIZE)
            val turn: Float = if (grey) 0f else 30f
            if (swatches.size < 2) swatches.add(Swatch.lit(hue + turn, saturation, light))
            if (swatches.size < 3) swatches.add(Swatch.lit(hue - turn, saturation, light))
            // Repeats change nothing when picking, they just keep the size fixed for blending
            while (swatches.size < SET_SIZE) swatches.add(swatches[swatches.size - 3])

            // A little darker than the cover, bright covers stay bright
            val tint: Float = hsl[1] * (1f - abs(hsl[2] - 0.5f) * 2f)
            hsl[2] = (hsl[2] * 0.88f).coerceIn(0.1f, 0.72f)
            // Off white counts as fully saturated, darkening it as is turns it orange
            hsl[1] = minOf(hsl[1], 2f * tint / (1f - abs(hsl[2] - 0.5f) * 2f))
            val top: Int = ColorUtils.HSLToColor(hsl)
            // Less colorful the less of the cover has color
            val wash: Float = saturation * between(0.3f, 0.75f, (share / 0.6f).coerceAtMost(1f))
            // Dark enough for text to stay readable over it
            val deep: Int = shade(hsl[0], hsl[1].coerceAtMost(0.6f), between(0.09f, 0.27f, light))
            return AcrylicPalette(
                top,
                ColorUtils.blendARGB(deep, shade(hue, wash, between(0.07f, 0.25f, light)), 0.5f),
                shade(hue, wash, between(0.02f, 0.21f, light)),
                light,
                swatches,
                gridOf(pixels, width, height),
            )
        }

        private fun gridOf(pixels: IntArray, width: Int, height: Int): IntArray {
            val sums = Array(GRID * GRID) { LongArray(4) }
            for (y in 0 until height) {
                val row: Int = (y * GRID / height).coerceAtMost(GRID - 1) * GRID
                for (x in 0 until width) {
                    val pixel: Int = pixels[y * width + x]
                    val sum: LongArray = sums[row + (x * GRID / width).coerceAtMost(GRID - 1)]
                    sum[0] += (pixel shr 16) and 0xFF
                    sum[1] += (pixel shr 8) and 0xFF
                    sum[2] += pixel and 0xFF
                    sum[3]++
                }
            }
            return IntArray(GRID * GRID) {
                val sum: LongArray = sums[it]
                val n: Long = sum[3].coerceAtLeast(1)
                Color.rgb((sum[0] / n).toInt(), (sum[1] / n).toInt(), (sum[2] / n).toInt())
            }
        }

        private fun binDistance(a: Int, b: Int): Int = abs(a - b).let { minOf(it, BINS - it) }

        private fun hueDistance(a: Float, b: Float): Float =
            abs(((a - b) % 360f + 540f) % 360f - 180f)
    }
}
