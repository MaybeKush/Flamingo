/*
 * Copyright (c) 2026 Auxio Project
 * PlaylistImporter.kt is part of Auxio.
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
 
package org.oxycblt.auxio.migrate

import javax.inject.Inject
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.stats.StatsRepository
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.musikr.Song

data class PlaylistImportResult(
    val created: Int,
    val skippedExisting: Int,
    val matchedSongs: Int,
    val missingSongs: Int,
    val ratings: Int,
)

/** Turns m3u text into real playlists (and ratings), matching entries to songs by path. */
class PlaylistImporter
@Inject
constructor(private val musicRepository: MusicRepository, private val stats: StatsRepository) {
    /** [playlists] is a list of (playlist name, m3u text). */
    suspend fun import(playlists: List<Pair<String, String>>): PlaylistImportResult {
        val library =
            musicRepository.library ?: throw IllegalStateException("Library isn't loaded yet")
        val exact = HashMap<String, Song>()
        val lower = HashMap<String, Song>()
        for (song in library.songs) {
            val key = song.statsKey()
            exact[key] = song
            lower.putIfAbsent(key.lowercase(), song)
        }

        var created = 0
        var skipped = 0
        var matchedSongs = 0
        var missingSongs = 0
        val ratings = HashMap<String, Int>()
        for ((name, text) in playlists) {
            val matched = mutableListOf<Song>()
            for (entry in parseM3u(text)) {
                val song = exact[entry.path] ?: lower[entry.path.lowercase()]
                if (song == null) {
                    missingSongs++
                    continue
                }
                matched.add(song)
                if (entry.rating > 0) ratings[song.statsKey()] = entry.rating
            }
            matchedSongs += matched.size
            if (musicRepository.library?.findPlaylistByName(name) != null) {
                skipped++
                continue
            }
            if (matched.isEmpty()) continue
            musicRepository.createPlaylist(name, matched)
            created++
        }
        stats.setRatings(ratings)
        return PlaylistImportResult(created, skipped, matchedSongs, missingSongs, ratings.size)
    }
}
