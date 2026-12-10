/*
 * Copyright (c) 2026 Auxio Project
 * PowerampImporter.kt is part of Auxio.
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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.inject.Inject
import org.oxycblt.auxio.image.covers.fetchedCoversDir
import org.oxycblt.auxio.image.covers.playlistCoversDir
import org.oxycblt.auxio.image.covers.selectedCoversDir
import org.oxycblt.auxio.music.MusicRepository

/** One-time import of what Poweramp exported: `.poweramp-backup` zip and `.m3u8` playlists. */
class PowerampImporter
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val tasks: TaskRunner,
    private val musicRepository: MusicRepository,
    private val playlistImporter: PlaylistImporter,
) {
    fun importPlaylists(uris: List<Uri>) {
        tasks.start("Importing playlists") { report ->
            val playlists = mutableListOf<Pair<String, String>>()
            for ((i, uri) in uris.withIndex()) {
                report(i, uris.size)
                val text =
                    context.contentResolver.openInputStream(uri)?.use { it.reader().readText() }
                        ?: continue
                playlists.add(displayName(uri).substringBeforeLast('.') to text)
            }
            val result = playlistImporter.import(playlists)
            buildString {
                append("Created ${result.created} playlists")
                if (result.skippedExisting > 0)
                    append(", skipped ${result.skippedExisting} that already exist")
                append(". ${result.matchedSongs} songs matched")
                if (result.missingSongs > 0) append(", ${result.missingSongs} not found")
                append(". ${result.ratings} ratings stored.")
            }
        }
    }

    fun importCovers(zipUri: Uri) {
        tasks.start("Importing covers") { report ->
            val fetched = context.fetchedCoversDir()
            val selected = context.selectedCoversDir()
            val playlistCovers = context.playlistCoversDir()
            var count = 0
            val input =
                context.contentResolver.openInputStream(zipUri)
                    ?: throw IllegalStateException("Can't open the file")
            ZipInputStream(BufferedInputStream(input, 1 shl 16)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val target =
                        when {
                            entry.isDirectory -> null
                            entry.name.startsWith("album_art/") -> fetched
                            entry.name.startsWith("selected_aa/") -> selected
                            entry.name.startsWith("selected_playlist/") -> playlistCovers
                            else -> null
                        }
                    val fileName = entry.name.substringAfterLast('/')
                    if (target != null && fileName.isNotEmpty() && !fileName.startsWith(".")) {
                        if (saveScaled(zip.readBytes(), File(target, fileName))) {
                            count++
                            if (count % 25 == 0) report(count, -1)
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            playlistImporter.claimCovers()
            musicRepository.requestIndex(false)
            "Imported $count covers. Rescanning your library so they show up."
        }
    }

    private fun saveScaled(data: ByteArray, out: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return false
        if (longest <= MAX_SIDE && data.size <= RAW_LIMIT) {
            out.writeBytes(data)
            return true
        }
        var sample = 1
        while (longest / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded =
            BitmapFactory.decodeByteArray(
                data,
                0,
                data.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return false
        val scale = MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height)
        val result =
            if (scale < 1f)
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            else decoded
        out.outputStream().use { result.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (result !== decoded) result.recycle()
        decoded.recycle()
        return true
    }

    private fun displayName(uri: Uri): String =
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Imported playlist"

    private companion object {
        const val MAX_SIDE = 1000
        const val RAW_LIMIT = 300_000
    }
}
