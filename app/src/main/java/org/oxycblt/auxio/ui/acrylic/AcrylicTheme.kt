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

import android.os.Handler
import android.os.Looper
import androidx.core.graphics.ColorUtils
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

private const val BRIGHT = 0.25f
private const val REBUILD_GAP_MS = 50L

/**
 * The playing song's colors, for the whole app when the acrylic "follow the song" setting is on.
 * [palette] stays null while it's off.
 */
object AcrylicTheme {
    // Weak, pages and lists come and go without saying goodbye
    private val followers: MutableSet<Follower> = Collections.newSetFromMap(WeakHashMap())

    private val handler = Handler(Looper.getMainLooper())
    private val __rebuilds = ArrayDeque<Follower>()
    private var __accent: Pair<Boolean, Int?>? = null

    // One at a time, all of them at once is the hitch you see on a song change
    private val rebuildNext =
        object : Runnable {
            override fun run() {
                val current: AcrylicPalette = palette ?: return
                __rebuilds.removeFirstOrNull()?.follow(current) ?: return
                handler.postDelayed(this, REBUILD_GAP_MS)
            }
        }

    var following = false
        set(value) {
            field = value
            if (value) return
            palette = null
            __accent = null
            __rebuilds.clear()
        }

    var palette: AcrylicPalette? = null
        set(value) {
            if (field == value) return
            field = value
            if (value == null) return
            // Theme first, so anything the followers build again gets the new accent
            retheme?.invoke(value)
            val accent: Pair<Boolean, Int?> = isBright(value) to hueOf(value)
            val newAccent: Boolean = accent != __accent
            __accent = accent
            if (newAccent) __rebuilds.clear()
            for (follower in followers.toList()) {
                if (!follower.rebuilds) follower.follow(value)
                else if (newAccent) __rebuilds.add(follower)
            }
            // Waits out the color fade
            handler.removeCallbacks(rebuildNext)
            if (__rebuilds.isNotEmpty()) handler.postDelayed(rebuildNext, COLOR_FADE_MS)
        }

    /** Swaps the activity's accent, set by the activity while it's alive. */
    var retheme: ((AcrylicPalette) -> Unit)? = null

    fun isBright(palette: AcrylicPalette): Boolean = palette.light > BRIGHT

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
        __rebuilds.remove(follower)
    }

    interface Follower {
        /** Building views again is heavy, so only for a new accent, and after the fade. */
        val rebuilds: Boolean
            get() = false

        fun follow(palette: AcrylicPalette)
    }
}
