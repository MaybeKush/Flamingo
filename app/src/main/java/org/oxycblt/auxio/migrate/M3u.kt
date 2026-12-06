/*
 * Copyright (c) 2026 Auxio Project
 * M3u.kt is part of Auxio.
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

data class M3uEntry(val path: String, val rating: Int)

/** Reads m3u/m3u8 text, picking up Poweramp's `#EXT-X-RATING:n` line before each path. */
fun parseM3u(text: String): List<M3uEntry> {
    val entries = mutableListOf<M3uEntry>()
    var rating = 0
    for (raw in text.lineSequence()) {
        val line = raw.trim().removePrefix("﻿")
        if (line.isEmpty()) continue
        if (line.startsWith("#EXT-X-RATING:")) {
            rating = line.substringAfter(':').trim().toIntOrNull()?.coerceIn(0, 5) ?: 0
            continue
        }
        if (line.startsWith("#")) continue
        entries.add(M3uEntry(line, rating))
        rating = 0
    }
    return entries
}

fun buildM3u(entries: List<M3uEntry>): String = buildString {
    appendLine("#EXTM3U")
    for (entry in entries) {
        appendLine("#EXT-X-RATING:${entry.rating}")
        appendLine(entry.path)
    }
}
