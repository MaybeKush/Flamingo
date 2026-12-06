/*
 * Copyright (c) 2026 Auxio Project
 * Lyrics.kt is part of Auxio.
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

data class LyricLine(val timeMs: Long, val text: String)

/** [synced] is false for plain text lyrics, then all [LyricLine.timeMs] are 0. */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** Index of the line playing at [positionMs], -1 before the first line or when not synced. */
    fun indexAt(positionMs: Long): Int {
        if (!synced) return -1
        var lo = 0
        var hi = lines.lastIndex
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else hi = mid - 1
        }
        return found
    }

    /** Back to text, the same thing [parse] reads. */
    fun toRaw(): String =
        lines.joinToString("\n") {
            if (!synced) it.text
            else {
                val total: Long = it.timeMs.coerceAtLeast(0)
                val min: Long = total / 60000
                val sec: Long = (total / 1000) % 60
                val cs: Long = (total % 1000) / 10
                "[%02d:%02d.%02d]%s".format(min, sec, cs, it.text)
            }
        }

    companion object {
        private val STAMP = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val OFFSET = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)

        fun parse(raw: String): Lyrics? {
            val text = raw.replace("\r\n", "\n").replace('\r', '\n')
            val offset = OFFSET.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val timed = mutableListOf<LyricLine>()
            val plain = mutableListOf<LyricLine>()
            for (line in text.split('\n')) {
                val stamps = STAMP.findAll(line).toList()
                val content = STAMP.replace(line, "").trim()
                if (stamps.isEmpty()) {
                    // Skips [ar:...] style header tags
                    if (line.startsWith("[") && line.contains(":") && line.endsWith("]")) continue
                    plain.add(LyricLine(0, line.trim()))
                    continue
                }
                for (stamp in stamps) {
                    val min = stamp.groupValues[1].toLong()
                    val sec = stamp.groupValues[2].toLong()
                    val frac = stamp.groupValues[3]
                    val ms =
                        when (frac.length) {
                            0 -> 0L
                            1 -> frac.toLong() * 100
                            2 -> frac.toLong() * 10
                            else -> frac.toLong()
                        }
                    timed.add(LyricLine((min * 60 + sec) * 1000 + ms - offset, content))
                }
            }
            if (timed.isNotEmpty()) return Lyrics(timed.sortedBy { it.timeMs }, true)
            val trimmed = plain.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
            return if (trimmed.isEmpty()) null else Lyrics(trimmed, false)
        }
    }
}
