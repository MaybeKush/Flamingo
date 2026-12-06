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

/** Remembers a list's zoom level in prefs and reports changes. */
class ZoomController(
    context: Context,
    private val key: String,
    private val onZoom: (Int) -> Unit,
) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    var level: Int = ListZoom.clamp(prefs.getInt(key, ListZoom.DEFAULT))
        private set

    fun step(delta: Int) {
        val next: Int = ListZoom.clamp(level + delta)
        if (next == level) return
        level = next
        prefs.edit().putInt(key, next).apply()
        onZoom(next)
    }
}
