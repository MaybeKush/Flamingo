/*
 * Copyright (c) 2026 Auxio Project
 * PixelateTransformation.kt is part of Auxio.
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
 
package org.oxycblt.auxio.image.coil

import android.graphics.Bitmap
import coil3.size.Size
import coil3.size.pxOrElse
import coil3.transform.Transformation
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Shrinks the cover to [grid] pixels on its long side, then blows it back up without smoothing. */
class PixelateTransformation(private val grid: Int) : Transformation() {
    override val cacheKey = "${javaClass.name}-$grid"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val long: Int = max(input.width, input.height)
        if (long <= grid) return input
        val width: Int = max(1, (grid * input.width / long.toFloat()).roundToInt())
        val height: Int = max(1, (grid * input.height / long.toFloat()).roundToInt())

        // Halving until close averages every source pixel, one big jump would skip most of them
        var small: Bitmap = input
        while (small.width > width * 2 && small.height > height * 2) {
            val half: Bitmap =
                Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
            if (small !== input) small.recycle()
            small = half
        }
        val shrunk: Bitmap = Bitmap.createScaledBitmap(small, width, height, true)
        if (small !== input && small !== shrunk) small.recycle()

        // Big enough that the view only shrinks it, so the blocks stay sharp
        val target: Int =
            max(size.width.pxOrElse { DEFAULT_PX }, size.height.pxOrElse { DEFAULT_PX })
        val scale: Int = max(1, ceil(min(target, MAX_PX) / grid.toFloat()).toInt())
        val out: Bitmap = Bitmap.createScaledBitmap(shrunk, width * scale, height * scale, false)
        if (out !== shrunk) shrunk.recycle()
        return out
    }

    private companion object {
        const val DEFAULT_PX = 1024
        const val MAX_PX = 2048
    }
}
