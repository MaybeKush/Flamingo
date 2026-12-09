/*
 * Copyright (c) 2026 Auxio Project
 * QueueEnd.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import org.oxycblt.auxio.R

/** What happens when the last song of the queue is done. Order is what gets saved. */
enum class QueueEnd {
    STOP,
    LOOP,
    NEXT,
    ALL;

    /** Moves on to the next artist, album, genre or playlist. */
    val nextCategory: Boolean
        get() = this == NEXT || this == ALL

    val icon: Int
        get() =
            when (this) {
                STOP -> R.drawable.ic_stop_one_24
                LOOP -> R.drawable.ic_repeat_on_24
                NEXT -> R.drawable.ic_arrow_next_24
                ALL -> R.drawable.ic_repeat_all_next_24
            }

    val nameRes: Int
        get() =
            when (this) {
                STOP -> R.string.lbl_queue_end_stop
                LOOP -> R.string.lbl_queue_end_loop
                NEXT -> R.string.lbl_queue_end_next
                ALL -> R.string.lbl_queue_end_all
            }

    val infoRes: Int
        get() =
            when (this) {
                STOP -> R.string.lng_queue_end_stop
                LOOP -> R.string.lng_queue_end_loop
                NEXT -> R.string.lng_queue_end_next
                ALL -> R.string.lng_queue_end_all
            }
}
