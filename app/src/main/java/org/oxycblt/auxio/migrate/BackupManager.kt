/*
 * Copyright (c) 2026 Auxio Project
 * BackupManager.kt is part of Auxio.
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

import android.content.Context
import android.net.Uri
import androidx.preference.PreferenceManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import org.json.JSONArray
import org.json.JSONObject
import org.oxycblt.auxio.image.CoverOverrides
import org.oxycblt.auxio.image.covers.playlistCoverFile
import org.oxycblt.auxio.image.covers.playlistCoversDir
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.stats.SongStats
import org.oxycblt.auxio.stats.StatsRepository
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.musikr.Playlist

/** Backs up what lives only in the app: playlists, ratings/stats, settings, playlist covers. */
class BackupManager
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val tasks: TaskRunner,
    private val musicRepository: MusicRepository,
    private val stats: StatsRepository,
    private val playlistImporter: PlaylistImporter,
) {
    fun export(uri: Uri) {
        tasks.start("Creating backup") { _ ->
            val library =
                musicRepository.library ?: throw IllegalStateException("Library isn't loaded yet")
            val allStats = stats.all()
            val ratings = allStats.associate { it.key to it.rating }
            val out =
                context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw IllegalStateException("Can't write the file")
            ZipOutputStream(out.buffered()).use { zip ->
                zip.put("stats.json", statsToJson(allStats).toString().toByteArray())
                for ((i, playlist) in library.playlists.withIndex()) {
                    val entries =
                        playlist.songs.map {
                            val key = it.statsKey()
                            M3uEntry(key, ratings[key] ?: 0)
                        }
                    val text = "#PLAYLIST:${playlist.name.raw}\n" + buildM3u(entries)
                    zip.put("playlists/$i.m3u8", text.toByteArray())
                    // Same number as its playlist, the uid changes when it's restored
                    val cover: File = context.playlistCoverFile(playlist.uid.toString())
                    if (cover.exists()) zip.put("playlist_covers/$i.jpg", cover.readBytes())
                }
                zip.put("settings.json", settingsToJson().toString().toByteArray())
            }
            "Backup saved: ${library.playlists.size} playlists, ${allStats.size} song records."
        }
    }

    fun restore(uri: Uri) {
        tasks.start("Restoring backup") { _ ->
            var restoredStats = emptyList<SongStats>()
            val playlists = mutableListOf<Pair<String, String>>()
            // Both by the number in their file name
            val names = HashMap<Int, String>()
            val covers = HashMap<Int, ByteArray>()
            var settings: JSONObject? = null
            val input =
                context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Can't open the file")
            ZipInputStream(input.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    when {
                        name == "stats.json" ->
                            restoredStats = statsFromJson(JSONArray(String(zip.readBytes())))
                        name == "settings.json" -> settings = JSONObject(String(zip.readBytes()))
                        name.startsWith("playlists/") -> {
                            val text = String(zip.readBytes())
                            val title =
                                text.lineSequence().firstOrNull { it.startsWith("#PLAYLIST:") }
                            val playlistName =
                                title?.removePrefix("#PLAYLIST:")?.trim()
                                    ?: name.substringAfterLast('/').substringBeforeLast('.')
                            playlists.add(playlistName to text)
                            numberOf(name)?.let { names[it] = playlistName }
                        }
                        name.startsWith("playlist_covers/") -> {
                            val fileName = name.substringAfterLast('/')
                            val number: Int? = numberOf(name)
                            if (number != null) covers[number] = zip.readBytes()
                            // Old backups name them by uid, good if the playlist is still around
                            else if (fileName.isNotEmpty() && !fileName.startsWith("."))
                                File(context.playlistCoversDir(), fileName)
                                    .writeBytes(zip.readBytes())
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            stats.putAll(restoredStats)
            val result = playlistImporter.import(playlists)
            for ((number, cover) in covers) {
                val playlist: Playlist =
                    names[number]?.let { musicRepository.library?.findPlaylistByName(it) }
                        ?: continue
                context.playlistCoverFile(playlist.uid.toString()).writeBytes(cover)
            }
            CoverOverrides.changed()
            settings?.let(::applySettings)
            "Restored ${restoredStats.size} song records and ${result.created} playlists " +
                "(${result.skippedExisting} already existed). Restart the app to apply settings."
        }
    }

    private fun numberOf(entry: String): Int? =
        entry.substringAfterLast('/').substringBeforeLast('.').toIntOrNull()

    private fun ZipOutputStream.put(name: String, data: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(data)
        closeEntry()
    }

    private fun statsToJson(list: List<SongStats>) =
        JSONArray().apply {
            for (s in list) put(
                JSONObject()
                    .put("key", s.key)
                    .put("rating", s.rating)
                    .put("playCount", s.playCount)
                    .put("lastPlayedMs", s.lastPlayedMs),
            )
        }

    private fun statsFromJson(array: JSONArray): List<SongStats> =
        (0 until array.length()).map {
            val o = array.getJSONObject(it)
            SongStats(
                o.getString("key"),
                o.optInt("rating"),
                o.optInt("playCount"),
                o.optLong("lastPlayedMs"),
            )
        }

    private fun settingsToJson(): JSONObject {
        val json = JSONObject()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        for ((key, value) in prefs.all) {
            val typed = JSONObject()
            when (value) {
                is Boolean -> typed.put("t", "b").put("v", value)
                is Int -> typed.put("t", "i").put("v", value)
                is Long -> typed.put("t", "l").put("v", value)
                is Float -> typed.put("t", "f").put("v", value.toDouble())
                is String -> typed.put("t", "s").put("v", value)
                is Set<*> -> typed.put("t", "ss").put("v", JSONArray(value.map { it.toString() }))
                else -> continue
            }
            json.put(key, typed)
        }
        return json
    }

    private fun applySettings(json: JSONObject) {
        val editor = PreferenceManager.getDefaultSharedPreferences(context).edit()
        for (key in json.keys()) {
            val typed = json.getJSONObject(key)
            when (typed.getString("t")) {
                "b" -> editor.putBoolean(key, typed.getBoolean("v"))
                "i" -> editor.putInt(key, typed.getInt("v"))
                "l" -> editor.putLong(key, typed.getLong("v"))
                "f" -> editor.putFloat(key, typed.getDouble("v").toFloat())
                "s" -> editor.putString(key, typed.getString("v"))
                "ss" -> {
                    val array = typed.getJSONArray("v")
                    editor.putStringSet(
                        key,
                        (0 until array.length()).map { array.getString(it) }.toSet(),
                    )
                }
            }
        }
        editor.apply()
    }
}
