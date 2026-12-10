/*
 * Copyright (c) 2021 Auxio Project
 * RepeatMode.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.state

import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R

/**
 * Represents the current repeat mode of the player.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
enum class RepeatMode {
    /**
     * Do not repeat. Songs are played immediately, and playback is paused when the queue repeats.
     */
    NONE,

    /** Loop the queue. Only controllers (headset, car, assistant) set it, not in the app's list. */
    ALL,

    /**
     * Repeat the current song. A Song will be continuously played until skipped. If configured,
     * playback may pause when a Song repeats.
     */
    TRACK,

    /** Stop after every song and rewind it. */
    STOP_ONE,

    /** Stop after every song with the next one ready. */
    STOP_NEXT;

    /** Whether this keeps the queue's stop marker right after the playing song. */
    val stops: Boolean
        get() = this == STOP_ONE || this == STOP_NEXT

    /**
     * Increment the mode.
     *
     * @return The next mode in declaration order, back to [NONE] after the last one.
     */
    fun increment() =
        when (this) {
            NONE -> TRACK
            ALL -> NONE
            TRACK -> STOP_ONE
            STOP_ONE -> STOP_NEXT
            STOP_NEXT -> NONE
        }

    /**
     * The integer representation of this instance.
     *
     * @see fromIntCode
     */
    val icon: Int
        get() =
            when (this) {
                NONE -> R.drawable.ic_repeat_off_24
                ALL -> R.drawable.ic_repeat_on_24
                TRACK -> R.drawable.ic_repeat_one_24
                STOP_ONE -> R.drawable.ic_stop_one_24
                STOP_NEXT -> R.drawable.ic_stop_next_24
            }

    /** The integer code representing this particular mode. */
    val intCode: Int
        get() =
            when (this) {
                NONE -> IntegerTable.REPEAT_MODE_NONE
                ALL -> IntegerTable.REPEAT_MODE_ALL
                TRACK -> IntegerTable.REPEAT_MODE_TRACK
                STOP_ONE -> IntegerTable.REPEAT_MODE_STOP_ONE
                STOP_NEXT -> IntegerTable.REPEAT_MODE_STOP_NEXT
            }

    val nameRes: Int
        get() =
            when (this) {
                NONE -> R.string.lbl_repeat_none
                ALL -> R.string.lbl_repeat_all
                TRACK -> R.string.lbl_repeat_track
                STOP_ONE -> R.string.lbl_repeat_stop_one
                STOP_NEXT -> R.string.lbl_repeat_stop_next
            }

    val infoRes: Int
        get() =
            when (this) {
                NONE -> R.string.lng_repeat_none
                ALL -> R.string.lng_repeat_all
                TRACK -> R.string.lng_repeat_track
                STOP_ONE -> R.string.lng_repeat_stop_one
                STOP_NEXT -> R.string.lng_repeat_stop_next
            }

    companion object {
        /** What the player offers, the loop queue mode left for the queue's end setting. */
        val selectable: List<RepeatMode> = entries.filter { it != ALL }

        /**
         * Convert a [RepeatMode] integer representation into an instance.
         *
         * @param intCode An integer representation of a [RepeatMode]
         * @return The corresponding [RepeatMode], or null if the [RepeatMode] is invalid.
         * @see RepeatMode.intCode
         */
        fun fromIntCode(intCode: Int) =
            when (intCode) {
                IntegerTable.REPEAT_MODE_NONE -> NONE
                IntegerTable.REPEAT_MODE_ALL -> ALL
                IntegerTable.REPEAT_MODE_TRACK -> TRACK
                IntegerTable.REPEAT_MODE_STOP_ONE -> STOP_ONE
                IntegerTable.REPEAT_MODE_STOP_NEXT -> STOP_NEXT
                else -> null
            }
    }
}
