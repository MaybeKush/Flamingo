/*
 * Copyright (c) 2026 Auxio Project
 * OverrideCovers.kt is part of Auxio.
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
 
package org.oxycblt.musikr.covers.override

import java.io.ByteArrayInputStream
import java.io.File as JavaFile
import org.oxycblt.musikr.covers.Cover
import org.oxycblt.musikr.covers.CoverResult
import org.oxycblt.musikr.covers.MemoryCover
import org.oxycblt.musikr.covers.MutableCovers
import org.oxycblt.musikr.covers.embedded.CoverIdentifier
import org.oxycblt.musikr.fs.File
import org.oxycblt.musikr.metadata.Metadata
import org.oxycblt.musikr.tag.parse.albumArtistNames
import org.oxycblt.musikr.tag.parse.albumName
import org.oxycblt.musikr.tag.parse.artistNames
import org.oxycblt.musikr.tag.parse.name

/**
 * Covers imported by the user (e.g. from Poweramp), stored as "Artist - Album.jpg" files.
 * [selectedDir] wins over embedded art, [fallbackDir] is only used when [src] finds nothing.
 */
class OverrideCovers(
    private val selectedDir: JavaFile,
    private val fallbackDir: JavaFile,
    private val src: MutableCovers<MemoryCover>,
    private val identifier: CoverIdentifier,
) : MutableCovers<MemoryCover> {
    private val selected: Map<String, JavaFile> by lazy { index(selectedDir) }
    private val fallback: Map<String, JavaFile> by lazy { index(fallbackDir) }

    override suspend fun obtain(id: String): CoverResult<MemoryCover> = CoverResult.Miss()

    override suspend fun create(file: File, metadata: Metadata): CoverResult<MemoryCover> {
        val keys = keysFor(metadata)
        findIn(selected, keys)?.let {
            return hit(it)
        }
        val embedded = src.create(file, metadata)
        if (embedded is CoverResult.Hit) return embedded
        findIn(fallback, keys)?.let {
            return hit(it)
        }
        return CoverResult.Miss()
    }

    override suspend fun cleanup(excluding: Collection<Cover>) = src.cleanup(excluding)

    private suspend fun hit(imageFile: JavaFile): CoverResult<MemoryCover> {
        val data = imageFile.readBytes()
        return CoverResult.Hit(OverrideCover(identifier.identify(data), data))
    }

    private fun findIn(index: Map<String, JavaFile>, keys: List<String>): JavaFile? {
        if (index.isEmpty()) return null
        for (key in keys) index[key]?.let {
            return it
        }
        return null
    }

    private fun keysFor(metadata: Metadata): List<String> {
        val albums = listOfNotNull(metadata.albumName(), metadata.name())
        val artistLists = listOfNotNull(metadata.albumArtistNames(), metadata.artistNames())
        val keys = LinkedHashSet<String>()
        for (album in albums) {
            for (artists in artistLists) {
                val variants = listOf(artists.joinToString("; "), artists.joinToString(", "))
                for (artist in variants + artists.take(1)) keys.add(
                    coverFileKey("$artist - $album"),
                )
            }
        }
        return keys.toList()
    }

    private fun index(dir: JavaFile): Map<String, JavaFile> {
        val files = dir.listFiles() ?: return emptyMap()
        return files.associateBy { it.nameWithoutExtension.lowercase() }
    }
}

/** Poweramp-style file name: anything but letters, digits and a few symbols becomes '_'. */
fun coverFileKey(name: String): String = buildString {
    for (c in name) append(if (c.isLetterOrDigit() || c in " -.!,$=") c else '_')
}
    .lowercase()

private class OverrideCover(override val id: String, private val data: ByteArray) : MemoryCover {
    override suspend fun open() = ByteArrayInputStream(data)

    override fun data() = data

    override fun hashCode(): Int = id.hashCode()

    override fun equals(other: Any?): Boolean = other is OverrideCover && id == other.id
}
