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
        const val MAX = 3
        const val DEFAULT = 1
        const val DETAILED_FROM = 2

        private val COVER_DP = intArrayOf(40, 56, 80, 108)
        private val TITLE_SP = floatArrayOf(14f, 16f, 18f, 20f)
        private val INFO_SP = floatArrayOf(12f, 14f, 15f, 16f)

        fun clamp(level: Int) = level.coerceIn(MIN, MAX)

        fun coverDp(level: Int) = COVER_DP[clamp(level)]

        fun titleSp(level: Int) = TITLE_SP[clamp(level)]

        fun infoSp(level: Int) = INFO_SP[clamp(level)]
    }
}
