/*
 * Copyright (c) 2024 Auxio Project
 * TagLibJNI.kt is part of Auxio.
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

import java.io.FileInputStream
import org.oxycblt.musikr.fs.File

internal object TagLibJNI {
    init {
        System.loadLibrary("tagJNI")
    }

    /**
     * Open a file and extract a tag.
     *
     * Note: This method is blocking and should be handled as such if calling from a coroutine.
     */
    fun open(deviceFile: File, fis: FileInputStream): MetadataResult {
        val inputStream = NativeInputStream(deviceFile, fis)
        val tag = openNative(inputStream)
        inputStream.close()
        return tag
    }

    fun open(name: String, fis: FileInputStream): MetadataResult {
        val inputStream = NativeInputStream(name, fis)
        val tag = openNative(inputStream)
        inputStream.close()
        return tag
    }

    private external fun openNative(inputStream: NativeInputStream): MetadataResult

    /**
     * Writes tags in place. Takes ownership of the fd (native fdopen closes it). Empty value
     * removes the tag.
     */
    fun write(fd: Int, tags: Map<String, String>): Boolean =
        writeNative(
            fd,
            tags.keys.toTypedArray(),
            // JNI's own UTF-8 breaks emoji and rare kanji
            tags.values.map { it.encodeToByteArray() }.toTypedArray(),
        )

    /** Replaces the front cover in place. Takes ownership of the fd. */
    fun writePicture(fd: Int, data: ByteArray, mime: String): Boolean =
        writePictureNative(fd, data, mime)

    private external fun writePictureNative(fd: Int, data: ByteArray, mime: String): Boolean

    private external fun writeNative(
        fd: Int,
        keys: Array<String>,
        values: Array<ByteArray>,
    ): Boolean
}
