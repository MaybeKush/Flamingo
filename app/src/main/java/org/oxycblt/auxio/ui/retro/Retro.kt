/*
 * Copyright (c) 2026 Auxio Project
 * Retro.kt is part of Auxio.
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
import android.util.TypedValue
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import org.oxycblt.auxio.R

/** Whether the Retro Pixel theme is the one applied. */
val Context.isRetro: Boolean
    get() {
        val value = TypedValue()
        return theme.resolveAttribute(R.attr.flamingoRetro, value, true) && value.data != 0
    }

// Chunky cut corners, a fraction of the view's size
fun cutShape(fraction: Float): ShapeAppearanceModel =
    ShapeAppearanceModel.builder()
        .setAllCorners(CornerFamily.CUT, 0f)
        .setAllCornerSizes(RelativeCornerSize(fraction))
        .build()
