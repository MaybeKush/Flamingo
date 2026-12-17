/*
 * Copyright (c) 2025 Auxio Project
 * AudioFingerprint.kt is part of Auxio.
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
 
package org.oxycblt.musikr.fs.mediastore

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore as AOSPMediaStore
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.fs.path.MediaStorePathInterpreter
import org.oxycblt.musikr.fs.saf.contentResolverSafe

/**
 * A cheap summary of the audio MediaStore knows about. It changes when a song is added, removed,
 * moved or rewritten, so comparing two of them tells if a full index could find anything new.
 */
internal object AudioFingerprint {
    /**
     * @param include Only count audio under these paths, null for all of it.
     * @param exclude Leave out audio under these paths.
     * @return The fingerprint, or null if it can't be told (no access, or a location MediaStore
     *   doesn't cover). Null means "assume something changed".
     */
    fun read(
        context: Context,
        factory: MediaStorePathInterpreter.Factory,
        include: List<Path>?,
        exclude: List<Path>,
        excludeNonMusic: Boolean,
    ): String? =
        try {
            readImpl(context, factory, include, exclude, excludeNonMusic)
        } catch (e: Exception) {
            null
        }

    private fun readImpl(
        context: Context,
        factory: MediaStorePathInterpreter.Factory,
        include: List<Path>?,
        exclude: List<Path>,
        excludeNonMusic: Boolean,
    ): String? {
        // Without access the query still works, it just shows nothing, which never changes
        if (!canSeeAudio(context)) return null
        // Same rows the explore step looks at
        var selector = "NOT ${AOSPMediaStore.Audio.Media.SIZE}=0"
        val args = mutableListOf<String>()
        if (excludeNonMusic) selector += " AND ${AOSPMediaStore.Audio.AudioColumns.IS_MUSIC}=1"
        if (include != null) {
            val selected = factory.createSelector(include) ?: return null
            selector += " AND (${selected.template})"
            args.addAll(selected.args)
        }
        if (exclude.isNotEmpty()) {
            factory.createSelector(exclude)?.let {
                selector += " AND NOT (${it.template})"
                args.addAll(it.args)
            }
        }
        val projection =
            arrayOf(
                AOSPMediaStore.Audio.AudioColumns._ID,
                AOSPMediaStore.Audio.AudioColumns.DATE_MODIFIED,
                AOSPMediaStore.Audio.AudioColumns.SIZE,
            ) + factory.projection
        val cursor =
            context.contentResolverSafe.query(
                AOSPMediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selector,
                args.toTypedArray(),
                // Same order every time, or the hash would change by itself
                "${AOSPMediaStore.Audio.AudioColumns._ID} ASC",
            ) ?: return null
        var hash = FNV_OFFSET
        var count = 0
        cursor.use {
            while (it.moveToNext()) {
                count++
                for (i in projection.indices) {
                    val part: Int =
                        if (i < NUMBERS) it.getLong(i).hashCode()
                        else it.getString(i)?.hashCode() ?: 0
                    hash = (hash xor part.toLong()) * FNV_PRIME
                }
            }
        }
        // Nothing there means MediaStore doesn't cover the folders, or can't be trusted for them
        if (count == 0) return null
        return "$count:${hash.toString(16)}"
    }

    private fun canSeeAudio(context: Context): Boolean {
        val allFiles: Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
        if (allFiles) return true
        val permission: String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    // The first columns of the projection are numbers
    private const val NUMBERS = 3
    private const val FNV_OFFSET = -3750763034362895579L
    private const val FNV_PRIME = 1099511628211L
}
