/*
 * Copyright (c) 2026 Auxio Project
 * HomeCategory.kt is part of Auxio.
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

import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.MusicType

/** A list the Home page can show. No category selected means the overview is shown. */
enum class HomeCategory(val titleRes: Int, val iconRes: Int, val type: MusicType) {
    ALL_SONGS(R.string.lbl_all_songs, R.drawable.ic_song_24, MusicType.SONGS),
    MOST_PLAYED(R.string.lbl_most_played, R.drawable.ic_star_24, MusicType.SONGS),
    RECENTLY_PLAYED(R.string.lbl_recently_played, R.drawable.ic_time_24, MusicType.SONGS),
    RECENTLY_ADDED(R.string.lbl_recently_added, R.drawable.ic_add_24, MusicType.SONGS),
    ALBUMS(R.string.lbl_albums, R.drawable.ic_album_24, MusicType.ALBUMS),
    ARTISTS(R.string.lbl_artists, R.drawable.ic_artist_24, MusicType.ARTISTS),
    GENRES(R.string.lbl_genres, R.drawable.ic_genre_24, MusicType.GENRES),
    // A list of folders, then the songs in whichever gets picked
    FOLDERS(R.string.lbl_folders, R.drawable.ic_folder_24, MusicType.SONGS),
    // Only a row in the overview that jumps to the Playlists page. Keep it last, the home button
    // setting is stored by position
    PLAYLISTS(R.string.lbl_playlists, R.drawable.ic_playlist_24, MusicType.PLAYLISTS);

    // Some of these are just All songs in a fixed order
    fun sort(): Sort? =
        when (this) {
            MOST_PLAYED -> Sort(Sort.Mode.ByPlayCount, Sort.Direction.DESCENDING)
            RECENTLY_PLAYED -> Sort(Sort.Mode.ByLastPlayed, Sort.Direction.DESCENDING)
            RECENTLY_ADDED -> Sort(Sort.Mode.ByDateAdded, Sort.Direction.DESCENDING)
            else -> null
        }
}
