/*
 * Copyright (c) 2023 Auxio Project
 * LaunchMemory.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Remembers enough of the last session to draw the player instantly on the next launch. */
@Singleton
class LaunchMemory @Inject constructor(@ApplicationContext context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("flamingo_launch", Context.MODE_PRIVATE)

    var hadSong: Boolean
        get() = prefs.getBoolean(KEY_HAD_SONG, false)
        set(value) {
            if (value != hadSong) prefs.edit { putBoolean(KEY_HAD_SONG, value) }
        }

    private var __opened = false

    /** True once per process, so a restore after the process died counts as a fresh open too. */
    fun takeFirstOpen(): Boolean {
        if (__opened) return false
        __opened = true
        return true
    }

    val lastTitle: String?
        get() = prefs.getString(KEY_TITLE, null)

    val lastArtist: String?
        get() = prefs.getString(KEY_ARTIST, null)

    fun rememberSong(title: String, artist: String) {
        if (title == lastTitle && artist == lastArtist) return
        prefs.edit {
            putString(KEY_TITLE, title)
            putString(KEY_ARTIST, artist)
        }
    }

    private companion object {
        const val KEY_HAD_SONG = "had_song"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
    }
}
