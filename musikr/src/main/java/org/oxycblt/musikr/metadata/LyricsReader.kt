/*
 * Copyright (c) 2026 Auxio Project
 * LyricsReader.kt is part of Auxio.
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
 
package org.oxycblt.musikr.metadata

import android.content.Context
import android.net.Uri
import java.io.FileInputStream

/** Pulls embedded lyrics out of a single file, on demand. Blocking, call off the main thread. */
object LyricsReader {
    fun read(context: Context, uri: Uri, fileName: String): String? {
        val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return fd.use {
            val fis = FileInputStream(it.fileDescriptor)
            val metadata =
                (TagLibJNI.open(fileName, fis) as? MetadataResult.Success)?.metadata
                    ?: return@use null
            fis.close()
            // Timed lyrics first, then plain ones
            metadata.id3v2["SYLT"]?.firstOrNull()
                ?: metadata.id3v2["USLT"]?.firstOrNull()
                ?: metadata.xiph["LYRICS"]?.firstOrNull()
                ?: metadata.xiph["UNSYNCEDLYRICS"]?.firstOrNull()
                ?: metadata.mp4["©lyr"]?.firstOrNull()
        }
    }
}
