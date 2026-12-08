/*
 * Copyright (c) 2026 Auxio Project
 * ListZoom.kt is part of Auxio.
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

/** Size steps for song rows, changed by pinching a list. */
class ListZoom {
    companion object {
        const val MIN = 0
        const val MAX = 7
        const val DEFAULT = 2
        const val LIBRARY_DEFAULT = 3
        const val DETAILED_FROM = 3
        const val STATS_FROM = 2
        const val QUEUE_DEFAULT = 1
        const val GRID_FROM = 5

        private val COVER_DP = intArrayOf(28, 40, 56, 80, 108, 0, 0, 0)
        private val TITLE_SP = floatArrayOf(12f, 14f, 16f, 18f, 20f, 12f, 13f, 14f)
        private val INFO_SP = floatArrayOf(10f, 12f, 14f, 15f, 16f, 10f, 11f, 12f)
        private val SPANS = intArrayOf(1, 1, 1, 1, 1, 4, 3, 2)

        fun clamp(level: Int) = level.coerceIn(MIN, MAX)

        fun coverDp(level: Int) = COVER_DP[clamp(level)]

        fun titleSp(level: Int) = TITLE_SP[clamp(level)]

        fun infoSp(level: Int) = INFO_SP[clamp(level)]

        fun spanCount(level: Int) = SPANS[clamp(level)]

        fun isGrid(level: Int) = clamp(level) >= GRID_FROM

        fun isDetailed(level: Int) = clamp(level) in DETAILED_FROM until GRID_FROM

        // Duration, plays and stars line, smaller rows put the first two on the right
        fun showStats(level: Int) = clamp(level) in STATS_FROM until GRID_FROM

        // Smallest level only shows the title
        fun showInfo(level: Int) = clamp(level) != MIN
    }
}
