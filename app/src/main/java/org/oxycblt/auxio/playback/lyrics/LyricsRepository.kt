/*
 * Copyright (c) 2026 Auxio Project
 * LyricsRepository.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.lyrics

import android.content.Context
import android.os.Environment
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.metadata.LyricsReader

/** Finds lyrics for a song: a .lrc next to the file first, then whatever is embedded in it. */
@Singleton
class LyricsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private var cachedKey: String? = null
    private var cached: Lyrics? = null

    val hasAllFilesAccess: Boolean
        get() = Environment.isExternalStorageManager()

    suspend fun load(song: Song): Lyrics? =
        withContext(Dispatchers.IO) {
            val key = song.uri.toString()
            if (key == cachedKey) return@withContext cached
            val found = sidecar(song) ?: embedded(song)
            cachedKey = key
            cached = found
            found
        }

    private fun sidecar(song: Song): Lyrics? {
        if (!hasAllFilesAccess) return null
        val root = song.path.volume.components?.unixString ?: return null
        val components = song.path.components.components
        if (components.isEmpty()) return null
        val base = components.last().substringBeforeLast('.')
        val dir = File("/$root/" + components.dropLast(1).joinToString("/"))
        val file = File(dir, "$base.lrc")
        if (!file.isFile) return null
        return runCatching { Lyrics.parse(file.readText()) }.getOrNull()
    }

    private fun embedded(song: Song): Lyrics? {
        val name = song.path.name ?: return null
        val raw =
            runCatching { LyricsReader.read(context, song.uri, name) }.getOrNull() ?: return null
        return Lyrics.parse(raw)
    }
}
