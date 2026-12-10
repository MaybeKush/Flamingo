/*
 * Copyright (c) 2026 Auxio Project
 * LyricsIndex.kt is part of Auxio.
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
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.oxycblt.auxio.search.plainWords
import org.oxycblt.musikr.Song

/**
 * Lyrics text of the library, filled in the background and kept on disk. Lyric search only knows
 * about the songs indexed so far, and files are never re-read once they're in here.
 */
@Singleton
class LyricsIndex
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val lyricsRepository: LyricsRepository,
) {
    private val texts = ConcurrentHashMap<String, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = File(context.noBackupFilesDir, "lyrics_index.tsv")
    private var __job: Job? = null
    private var __loaded = false

    /** How many songs have been looked at so far. */
    val indexed: Int
        get() = texts.size

    fun textOf(song: Song): String? = texts[key(song)]

    /** The saved index already knows this song has lyrics, so no file needs opening. */
    fun hasText(song: Song): Boolean {
        loadFromDisk()
        return !texts[key(song)].isNullOrEmpty()
    }

    /** Starts (or continues) indexing [songs]. Safe to call whenever. */
    fun start(songs: Collection<Song>) {
        if (__job?.isActive == true) return
        __job = scope.launch {
            loadFromDisk()
            var sinceSave = 0
            for (song in songs) {
                ensureActive()
                val k: String = key(song)
                if (texts.containsKey(k)) continue
                // Empty means checked and nothing there, so it isn't read again
                texts[k] = plain(runCatching { lyricsRepository.textOf(song) }.getOrNull())
                if (++sinceSave >= SAVE_EVERY) {
                    sinceSave = 0
                    save()
                }
            }
            save()
        }
    }

    /** Reads [song] again, for when its lyrics changed. */
    suspend fun reread(song: Song) {
        loadFromDisk()
        texts[key(song)] = plain(lyricsRepository.textOf(song))
    }

    /** Writes the index out, if it was ever loaded. */
    fun flush() {
        if (__loaded) save()
    }

    private fun key(song: Song): String = song.uid.toString()

    // Blank would read as no lyrics at all, so a lone "♪" stays as it is
    private fun plain(text: String?): String =
        if (text == null) "" else plainWords(text).ifEmpty { text }

    @Synchronized
    private fun loadFromDisk() {
        if (__loaded) return
        __loaded = true
        runCatching {
            // It used to be in the cache, which android can empty
            val old = File(context.cacheDir, "lyrics_index.tsv")
            if (old.isFile && !file.exists()) old.renameTo(file)
            if (!file.isFile) return
            file.forEachLine {
                val tab: Int = it.indexOf('\t')
                if (tab > 0) texts[it.substring(0, tab)] = plain(it.substring(tab + 1))
            }
        }
    }

    @Synchronized
    private fun save() {
        runCatching {
            // Written aside first, so the app dying halfway can't cut the index short
            val temp = File(file.path + ".tmp")
            temp.bufferedWriter().use { out ->
                for ((k, v) in texts) {
                    out.write(k)
                    out.write("\t")
                    out.write(v.replace('\t', ' ').replace('\n', ' '))
                    out.newLine()
                }
            }
            temp.renameTo(file)
        }
    }

    private companion object {
        const val SAVE_EVERY = 300
    }
}
