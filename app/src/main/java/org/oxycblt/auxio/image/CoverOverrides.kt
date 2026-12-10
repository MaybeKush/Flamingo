/*
 * Copyright (c) 2026 Auxio Project
 * CoverOverrides.kt is part of Auxio.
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
 
package org.oxycblt.auxio.image

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import org.oxycblt.auxio.image.covers.coverFileKey
import org.oxycblt.auxio.image.covers.songCoverFile
import org.oxycblt.auxio.image.covers.songCoversDir
import org.oxycblt.musikr.Song

/**
 * Covers the user picked for single songs. They are shown right away, without waiting for the
 * library to be re-indexed, and every cover on screen is told to redraw when one changes.
 */
object CoverOverrides {
    private val listeners = mutableSetOf<() -> Unit>()
    private var known: MutableSet<String>? = null
    private val main = Handler(Looper.getMainLooper())

    @Synchronized
    fun forSong(context: Context, song: Song): File? {
        val names: MutableSet<String> =
            known
                ?: (context.songCoversDir().list()?.toMutableSet() ?: mutableSetOf()).also {
                    known = it
                }
        val uid: String = song.uid.toString()
        return if ("${coverFileKey(uid)}.jpg" in names) context.songCoverFile(uid) else null
    }

    /** Keeps [bytes] as the cover of [song]. */
    @Synchronized
    fun saveSong(context: Context, song: Song, bytes: ByteArray) {
        val uid: String = song.uid.toString()
        context.songCoverFile(uid).writeBytes(bytes)
        known?.add("${coverFileKey(uid)}.jpg")
        changed()
    }

    @Synchronized
    fun listen(listener: () -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun unlisten(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Tell every cover on screen to load again. */
    fun changed() {
        main.post {
            // Read once it runs, a page can be left before that
            val all: List<() -> Unit> = synchronized(this) { listeners.toList() }
            all.forEach { it() }
        }
    }
}
