/*
 * Copyright (c) 2026 Auxio Project
 * ZoomController.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list.recycler

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Remembers a list's zoom level in prefs and reports changes. */
class ZoomController(
    context: Context,
    key: String,
    private val max: Int = ListZoom.MAX,
    default: Int = ListZoom.DEFAULT,
    private val onZoom: (Int) -> Unit,
) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    // v2 because the levels were remapped when grids were added
    private val key: String = "${key}_v2"

    var level: Int = ListZoom.clamp(prefs.getInt(this.key, default)).coerceAtMost(max)
        private set

    fun step(delta: Int) {
        val next: Int = ListZoom.clamp(level + delta).coerceAtMost(max)
        if (next == level) return
        level = next
        prefs.edit().putInt(key, next).apply()
        onZoom(next)
    }
}

/** Matches the column count of a grid layout to a zoom level. */
fun RecyclerView.applyZoomSpan(level: Int) {
    (layoutManager as? GridLayoutManager)?.spanCount = ListZoom.spanCount(level)
}
