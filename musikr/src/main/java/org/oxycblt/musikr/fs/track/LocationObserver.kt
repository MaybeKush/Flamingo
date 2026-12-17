/*
 * Copyright (c) 2025 Auxio Project
 * LocationObserver.kt is part of Auxio.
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
 
package org.oxycblt.musikr.fs.track

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore as AOSPMediaStore

internal class LocationObserver(
    private val context: Context,
    uri: Uri,
    private val onUpdate: () -> Unit,
) : ContentObserver(Handler(Looper.getMainLooper())), Runnable {
    private val handler = Handler(Looper.getMainLooper())

    init {
        context.applicationContext.contentResolver.registerContentObserver(uri, true, this)
    }

    fun release() {
        handler.removeCallbacks(this)
        context.applicationContext.contentResolver.unregisterContentObserver(this)
    }

    override fun onChange(selfChange: Boolean) {
        // Batch rapid-fire updates into a single callback after delay
        handler.removeCallbacks(this)
        handler.postDelayed(this, REINDEX_DELAY_MS)
    }

    override fun run() {
        onUpdate()
    }

    private companion object {
        const val REINDEX_DELAY_MS = 500L
    }
}

/**
 * Watches the audio MediaStore knows about. Any file that lands on the device shows up there within
 * a second or so, however it got there, which the folder providers don't promise.
 */
internal fun observeAudio(context: Context, onUpdate: () -> Unit): List<LocationObserver> {
    val uris = mutableListOf(AOSPMediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
    // Newer versions notify under the volume's own name instead of the generic one
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        uris.add(AOSPMediaStore.Audio.Media.getContentUri(AOSPMediaStore.VOLUME_EXTERNAL_PRIMARY))
    return uris.mapNotNull {
        try {
            LocationObserver(context, it, onUpdate)
        } catch (e: Exception) {
            null
        }
    }
}
