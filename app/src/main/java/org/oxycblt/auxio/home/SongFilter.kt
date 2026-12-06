/*
 * Copyright (c) 2026 Auxio Project
 * SongFilter.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home

import org.oxycblt.auxio.stats.SongStats
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

data class SongFilter(val minRating: Int = 0, val addedWithinDays: Int = 0, val text: String = "") {
    val isActive: Boolean
        get() = minRating > 0 || addedWithinDays > 0 || text.isNotBlank()

    fun apply(songs: List<Song>, stats: Map<String, SongStats>, nowMs: Long): List<Song> {
        if (!isActive) return songs
        val needle = text.trim().lowercase()
        val cutoff = nowMs - addedWithinDays * DAY_MS
        return songs.filter { song ->
            if (minRating > 0 && (stats[song.statsKey()]?.rating ?: 0) < minRating)
                return@filter false
            if (addedWithinDays > 0 && song.addedMs < cutoff) return@filter false
            if (needle.isNotEmpty()) {
                val haystack = buildString {
                    append(raw(song.name)).append(' ')
                    append(raw(song.album.name)).append(' ')
                    song.artists.forEach { append(raw(it.name)).append(' ') }
                    song.genres.forEach { append(raw(it.name)).append(' ') }
                }
                    .lowercase()
                if (!haystack.contains(needle)) return@filter false
            }
            true
        }
    }

    private fun raw(name: Name): String = (name as? Name.Known)?.raw ?: ""

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
