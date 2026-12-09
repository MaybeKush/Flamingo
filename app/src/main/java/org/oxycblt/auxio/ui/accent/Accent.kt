/*
 * Copyright (c) 2021 Auxio Project
 * Accent.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.accent

import org.oxycblt.auxio.R
import timber.log.Timber as L

private val accentNames =
    intArrayOf(
        R.string.clr_orange,
        R.string.clr_cyan,
        R.string.clr_blue,
        R.string.clr_violet,
        R.string.clr_hot_pink,
        R.string.clr_cherry_red,
        R.string.clr_leaf_green,
    )

private val accentThemes =
    intArrayOf(
        R.style.ThemeOverlay_Flamingo_Orange,
        R.style.ThemeOverlay_Flamingo_Cyan,
        R.style.ThemeOverlay_Flamingo_Blue,
        R.style.ThemeOverlay_Flamingo_Violet,
        0,
        R.style.ThemeOverlay_Flamingo_CherryRed,
        R.style.ThemeOverlay_Flamingo_LeafGreen,
    )

private val accentRetroThemes =
    intArrayOf(
        R.style.ThemeOverlay_Flamingo_Orange_Retro,
        R.style.ThemeOverlay_Flamingo_Cyan_Retro,
        R.style.ThemeOverlay_Flamingo_Blue_Retro,
        R.style.ThemeOverlay_Flamingo_Violet_Retro,
        0,
        R.style.ThemeOverlay_Flamingo_CherryRed_Retro,
        R.style.ThemeOverlay_Flamingo_LeafGreen_Retro,
    )

private val accentGlassThemes =
    intArrayOf(
        R.style.ThemeOverlay_Flamingo_Orange_Glass,
        R.style.ThemeOverlay_Flamingo_Cyan_Glass,
        R.style.ThemeOverlay_Flamingo_Blue_Glass,
        R.style.ThemeOverlay_Flamingo_Violet_Glass,
        0,
        R.style.ThemeOverlay_Flamingo_CherryRed_Glass,
        R.style.ThemeOverlay_Flamingo_LeafGreen_Glass,
    )

private val accentPrimaryColors =
    intArrayOf(
        R.color.accent_orange,
        R.color.accent_cyan,
        R.color.accent_blue,
        R.color.accent_violet,
        R.color.accent_hot_pink,
        R.color.accent_cherry_red,
        R.color.accent_leaf_green,
    )

/**
 * An accent color the user can lay over a theme.
 *
 * @param index The unique number for this particular accent.
 * @author Alexander Capehart (OxygenCobalt)
 */
class Accent private constructor(val index: Int) {
    /** The name of this [Accent]. */
    val name: Int
        get() = accentNames[index]

    /** Theme overlays for each style, 0 when the style already has this color. */
    val theme: Int
        get() = accentThemes[index]

    val retroTheme: Int
        get() = accentRetroThemes[index]

    val glassTheme: Int
        get() = accentGlassThemes[index]

    /** The accent's primary color. */
    val primary: Int
        get() = accentPrimaryColors[index]

    override fun equals(other: Any?) = other is Accent && index == other.index

    override fun hashCode() = index.hashCode()

    companion object {
        /**
         * Create a new instance.
         *
         * @param index The unique number for this particular accent.
         * @return A new [Accent] with the specified [index]. If [index] is not within the range of
         *   valid accents, [index] will be [DEFAULT] instead.
         */
        fun from(index: Int): Accent {
            if (index !in 0 until MAX) {
                L.w("Accent is out of bounds [idx: $index]")
                return Accent(DEFAULT)
            }
            return Accent(index)
        }

        /** Hot pink. */
        const val DEFAULT = 4

        /** The amount of valid accents. */
        val MAX = accentNames.size
    }
}
