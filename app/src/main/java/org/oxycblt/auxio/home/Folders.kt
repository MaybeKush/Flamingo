/*
 * Copyright (c) 2026 Auxio Project
 * Folders.kt is part of Auxio.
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

import org.oxycblt.musikr.Song
import org.oxycblt.musikr.fs.Path

/** A directory with songs directly inside it. */
data class Folder(val key: String, val path: Path, val count: Int)

/** What the Home page is showing. No category is the main menu. */
data class HomePlace(val category: HomeCategory?, val folder: String? = null) {
    val isFolderList: Boolean
        get() = category == HomeCategory.FOLDERS && folder == null

    // Neither of these is a list of songs
    val isMenu: Boolean
        get() = category == null || isFolderList
}

// The readable path changes with the system language, this doesn't
fun Song.folderKey(): String {
    val volume = path.volume
    val id: String = volume.mediaStoreName ?: volume.components?.unixString ?: volume.toString()
    return "$id/${path.directory.components.unixString}"
}

fun List<Song>.intoFolders(): List<Folder> = groupBy {
    it.folderKey()
}
    .map { (key, songs) -> Folder(key, songs.first().path.directory, songs.size) }
    .sortedWith(compareBy<Folder> { it.path.name?.lowercase() ?: "" }.thenBy { it.key })
