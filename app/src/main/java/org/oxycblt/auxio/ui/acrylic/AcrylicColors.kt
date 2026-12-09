/*
 * Copyright (c) 2026 Auxio Project
 * AcrylicColors.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.acrylic

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.image.CoverOverrides
import org.oxycblt.auxio.ui.glass.GlassWall
import org.oxycblt.auxio.ui.glass.frost
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.covers.Cover
import timber.log.Timber as L

@Singleton
class AcrylicColors
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val imageLoader: ImageLoader,
) {
    private val cache = LruCache<String, AcrylicPalette>(64)
    private val walls = LruCache<String, Bitmap>(16)

    /** The art that stands for a bunch of songs. */
    fun artOf(songs: Collection<Song>): Any? = songs.firstNotNullOfOrNull {
        CoverOverrides.forSong(context, it) ?: it.cover
    }

    suspend fun of(art: Any?): AcrylicPalette {
        if (art == null) return AcrylicPalette.DEFAULT
        val key: String = keyOf(art)
        cache.get(key)?.let {
            return it
        }
        val palette: AcrylicPalette =
            read(art) { AcrylicPalette.from(it) } ?: return AcrylicPalette.DEFAULT
        // The fallback changes with the accent
        if (palette !== AcrylicPalette.DEFAULT) cache.put(key, palette)
        return palette
    }

    /** The blurred version the glass theme puts behind things. */
    suspend fun wallOf(art: Any?): Bitmap? {
        if (art == null) return null
        val key: String = keyOf(art)
        walls.get(key)?.let {
            return it
        }
        val wall: Bitmap = read(art) { frost(it) } ?: return null
        walls.put(key, wall)
        return wall
    }

    private fun keyOf(art: Any): String =
        when (art) {
            is File -> art.path + art.lastModified()
            is Cover -> art.id
            else -> art.toString()
        }

    private suspend fun <T> read(art: Any, use: (Bitmap) -> T): T? {
        // A tiny software copy, the shown one may be a hardware bitmap that can't be read
        val request: ImageRequest.Builder =
            ImageRequest.Builder(context).data(art).size(64, 64).allowHardware(false)
        if (art is File) request.memoryCacheKeyExtra("mtime", art.lastModified().toString())
        val result = imageLoader.execute(request.build()) as? SuccessResult
        return withContext(Dispatchers.Default) {
            runCatching { result?.image?.toBitmap()?.let(use) }
                .onFailure { L.e("Could not read colors: $it") }
                .getOrNull()
        }
    }
}

/** The colors of the playing song, shared by everything around the player. */
@HiltViewModel
class AcrylicViewModel @Inject constructor(private val colors: AcrylicColors) : ViewModel() {
    private val _palette = MutableStateFlow(AcrylicPalette.DEFAULT)
    val palette: StateFlow<AcrylicPalette>
        get() = _palette

    private var __job: Job? = null
    private var __hadSong = false

    fun setSong(song: Song?) {
        __job?.cancel()
        if (song == null) {
            // This outlives the restart for a new accent
            if (!__hadSong) _palette.value = AcrylicPalette.DEFAULT
            return
        }
        __hadSong = true
        __job = viewModelScope.launch { _palette.value = colors.of(colors.artOf(listOf(song))) }
    }

    fun setWall(song: Song?) {
        __job?.cancel()
        if (song == null) return
        __job = viewModelScope.launch { GlassWall.show(colors.wallOf(colors.artOf(listOf(song)))) }
    }
}
