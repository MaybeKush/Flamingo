/*
 * Copyright (c) 2026 Auxio Project
 * UidPins.kt is part of Auxio.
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
 
package org.oxycblt.auxio.music

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.fs.Path

/**
 * A song's uid is made from its tags. Playlists, queues, lyrics, volumes and covers all go by it,
 * so a song edited in the app keeps the one it had before.
 */
class UidPins @Inject constructor(@ApplicationContext context: Context) {
    private val __prefs: SharedPreferences =
        context.getSharedPreferences("uid_pins", Context.MODE_PRIVATE)

    // Has to be on disk before the tags are
    @SuppressLint("ApplySharedPref")
    fun pin(song: Song) {
        __prefs.edit().putString(song.statsKey(), song.uid.toString()).commit()
    }

    fun lookup(): (Path) -> Music.UID? {
        val pins: Map<String, *> = __prefs.all
        if (pins.isEmpty()) return { null }
        return { path -> (pins[path.statsKey()] as? String)?.let { Music.UID.fromString(it) } }
    }
}
