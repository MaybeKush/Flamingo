/*
 * Copyright (c) 2026 Auxio Project
 * AcrylicTheme.kt is part of Auxio.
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

import androidx.core.graphics.ColorUtils
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * The playing song's colors, for the whole app when the acrylic "follow the song" setting is on.
 * [palette] stays null while it's off.
 */
object AcrylicTheme {
    // Weak, pages and lists come and go without saying goodbye
    private val followers: MutableSet<Follower> = Collections.newSetFromMap(WeakHashMap())

    var following = false
        set(value) {
            field = value
            if (!value) palette = null
        }

    var palette: AcrylicPalette? = null
        set(value) {
            if (field == value) return
            field = value
            if (value == null) return
            // Theme first, so anything the followers build again gets the new accent
            retheme?.invoke(value)
            for (follower in followers.toList()) follower.follow(value)
        }

    /** Swaps the activity's accent, set by the activity while it's alive. */
    var retheme: ((AcrylicPalette) -> Unit)? = null

    /** Which of the R.array.acrylic_hues accents fits [palette], null keeps the picked accent. */
    fun hueOf(palette: AcrylicPalette): Int? {
        if (palette === AcrylicPalette.DEFAULT) return null
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(palette.primary.glow, hsl)
        if (hsl[1] < 0.2f) return null
        return (hsl[0] / 10f).roundToInt() % 36
    }

    fun add(follower: Follower) {
        followers.add(follower)
    }

    fun remove(follower: Follower) {
        followers.remove(follower)
    }

    interface Follower {
        fun follow(palette: AcrylicPalette)
    }
}
