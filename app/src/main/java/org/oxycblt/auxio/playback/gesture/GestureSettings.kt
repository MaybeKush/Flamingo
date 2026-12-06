/*
 * Copyright (c) 2026 Auxio Project
 * GestureSettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.gesture

import android.content.Context
import androidx.preference.PreferenceManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.oxycblt.auxio.R

enum class SwipeDirection {
    LEFT,
    RIGHT,
    UP,
    DOWN,
}

enum class GestureAction(val intCode: Int) {
    NONE(0),
    NEXT(1),
    PREVIOUS(2),
    SEEK_FORWARD(3),
    SEEK_BACKWARD(4),
    PLAY_PAUSE(5),
    SHUFFLE(6),
    REPEAT(7),
    OPEN_QUEUE(8),
    CLOSE_PLAYER(9),
    OPEN_LYRICS(10);

    companion object {
        fun fromIntCode(code: Int) = entries.firstOrNull { it.intCode == code } ?: NONE
    }
}

/**
 * Which action each swipe on the player cover runs. Read live, so setting changes apply at once.
 */
class GestureSettings @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    fun actionFor(direction: SwipeDirection): GestureAction {
        val (key, default) =
            when (direction) {
                SwipeDirection.LEFT -> R.string.set_key_gesture_left to GestureAction.NEXT
                SwipeDirection.RIGHT -> R.string.set_key_gesture_right to GestureAction.PREVIOUS
                SwipeDirection.UP -> R.string.set_key_gesture_up to GestureAction.OPEN_LYRICS
                SwipeDirection.DOWN -> R.string.set_key_gesture_down to GestureAction.CLOSE_PLAYER
            }
        return GestureAction.fromIntCode(prefs.getInt(context.getString(key), default.intCode))
    }

    fun backAction(): BackAction =
        BackAction.fromIntCode(
            prefs.getInt(
                context.getString(R.string.set_key_back_action),
                BackAction.DEFAULT.intCode,
            ),
        )
}

/** What the back button does when there is nothing left to close or pop. */
enum class BackAction(val intCode: Int) {
    DEFAULT(0),
    OPEN_PLAYER(1),
    GO_TO_PLAYING(2),
    DO_NOTHING(3);

    companion object {
        fun fromIntCode(code: Int) = entries.firstOrNull { it.intCode == code } ?: DEFAULT
    }
}
