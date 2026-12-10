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
import android.os.Build
import android.os.Environment
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.music.resolve
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.metadata.LyricsReader
import org.oxycblt.musikr.tag.Name

/** Finds lyrics for a song: a .lrc next to the file first, then whatever is embedded in it. */
@Singleton
class LyricsRepository
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val online: LyricsOnline,
) {
    private val WHITESPACE = Regex("\\s+")
    private var cachedKey: String? = null
    private var cached: Lyrics? = null

    val hasAllFilesAccess: Boolean
        // Older Android only needs the normal storage permission
        get() =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    private val overrideDir: File by lazy { File(context.filesDir, "lyrics").apply { mkdirs() } }
    private val failedOnline = mutableSetOf<String>()
    private val prefs by lazy {
        context.getSharedPreferences("flamingo_lyrics", Context.MODE_PRIVATE)
    }

    suspend fun load(song: Song): Lyrics? =
        withContext(Dispatchers.IO) {
            val key = song.uri.toString()
            if (key == cachedKey) return@withContext cached
            val found = find(song)
            cachedKey = key
            cached = found
            found
        }

    fun offsetMs(song: Song): Long = prefs.getLong("offset_${song.uid}", 0)

    fun setOffsetMs(song: Song, offset: Long) {
        val editor = prefs.edit()
        if (offset == 0L) editor.remove("offset_${song.uid}")
        else editor.putLong("offset_${song.uid}", offset)
        editor.apply()
    }

    /** What the editor starts with. */
    suspend fun raw(song: Song): String? = load(song)?.toRaw()

    /** Plain lowercase lyrics text for searching, without touching the single-entry cache. */
    suspend fun textOf(song: Song): String? =
        withContext(Dispatchers.IO) {
            val found: Lyrics = find(song) ?: return@withContext null
            found.lines.joinToString(" ") { it.text }.lowercase().replace(WHITESPACE, " ")
        }

    /** Whether the user emptied this song's lyrics on purpose, then we don't go looking again. */
    fun isCleared(song: Song): Boolean = overrideFile(song).let { it.isFile && it.length() == 0L }

    fun canAutoFetch(song: Song): Boolean =
        !isCleared(song) && !failedOnline.contains(song.uri.toString())

    /** Title and artist to search with, an unknown artist is left blank. */
    fun searchTitle(song: Song): String = song.name.resolve(context)

    fun searchArtist(song: Song): String =
        (song.artists.firstOrNull()?.name as? Name.Known)?.raw ?: ""

    /** Looks the song up online and keeps the best match, null if there is none. */
    suspend fun fetchOnline(song: Song): Lyrics? {
        val match: LyricsCandidate? =
            online.best(searchTitle(song), searchArtist(song), (song.durationMs / 1000).toInt())
        val raw: String? = match?.raw
        if (raw == null || !save(song, raw)) {
            failedOnline.add(song.uri.toString())
            return null
        }
        return load(song)
    }

    /** Saves the best match without loading it, throws if the server couldn't be asked. */
    suspend fun fetchQuietly(song: Song): Boolean {
        val seconds: Int = (song.durationMs / 1000).toInt()
        val match: LyricsCandidate? =
            online.bestOrThrow(searchTitle(song), searchArtist(song), seconds)
        val raw: String? = match?.raw
        if (raw == null) {
            markMissed(song)
            return false
        }
        if (save(song, raw)) return true
        markMissed(song)
        return false
    }

    /** Online had nothing for this song lately, so the bulk search leaves it alone for a while. */
    fun recentlyMissed(song: Song): Boolean =
        System.currentTimeMillis() - prefs.getLong("miss_${song.uid}", 0) < MISS_MEMORY_MS

    private fun markMissed(song: Song) {
        prefs.edit().putLong("miss_${song.uid}", System.currentTimeMillis()).apply()
    }

    /** Has lyrics from anywhere, or was emptied on purpose. */
    suspend fun hasLyrics(song: Song): Boolean =
        withContext(Dispatchers.IO) {
            isCleared(song) || runCatching { find(song) }.getOrNull() != null
        }

    suspend fun search(title: String, artist: String): List<LyricsCandidate> =
        online.search(title, artist)

    /** Saves [raw] as this song's lyrics. False if there was nothing in it to show. */
    suspend fun save(song: Song, raw: String): Boolean =
        withContext(Dispatchers.IO) {
            if (Lyrics.parse(raw) == null) return@withContext false
            overrideFile(song).writeText(raw)
            failedOnline.remove(song.uri.toString())
            prefs.edit().remove("miss_${song.uid}").apply()
            cachedKey = null
            true
        }

    /** Takes the lyrics away, even ones from a file or the tags. */
    suspend fun clear(song: Song) =
        withContext(Dispatchers.IO) {
            overrideFile(song).writeText("")
            setOffsetMs(song, 0)
            cachedKey = null
        }

    private fun find(song: Song): Lyrics? {
        val file = overrideFile(song)
        if (file.isFile) return if (file.length() == 0L) null else Lyrics.parse(file.readText())
        return sidecar(song) ?: embedded(song)
    }

    private fun overrideFile(song: Song): File {
        val digest = MessageDigest.getInstance("MD5").digest(song.uid.toString().toByteArray())
        return File(overrideDir, digest.joinToString("") { "%02x".format(it) } + ".lrc")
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

    private companion object {
        const val MISS_MEMORY_MS = 7L * 24 * 60 * 60 * 1000
    }
}
